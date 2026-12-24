package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.Holdings
import io.github.yong203.quant.toss.TossClient
import io.github.yong203.quant.toss.TossException
import io.github.yong203.quant.toss.TradeStream
import io.github.yong203.quant.toss.backoff
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 주기적으로 조회하는 값. 조회에 실패하면 마지막 값을 남기고 [fresh]를 끈다. */
data class Feed<out T>(val value: T? = null, val fresh: Boolean = false, val error: TossException? = null) {
    fun failed(error: TossException): Feed<T> = copy(fresh = false, error = error)
}

sealed interface Connection {
    data object Connecting : Connection
    data object Live : Connection
    data object Disconnected : Connection

    /** 구독할 종목이 없다. */
    data object Idle : Connection

    /** 서버가 구독 선언을 거부해 체결을 받지 못한다. */
    data class Refused(val code: String) : Connection

    /** 다시 해도 안 되는 오류로 모든 조회를 멈췄다. */
    data class Blocked(val error: TossException) : Connection
}

/**
 * @property previousClose 등락률의 기준인 전 거래일 종가. 아직 받지 못했거나 없으면 null.
 * @property time 체결 시각. 서버가 주지 않으면 시세를 받은 때다.
 * @property day 시세가 속한 거래일. 달력이 없어 알 수 없으면 null.
 */
data class Quote(
    val price: BigDecimal,
    val previousClose: BigDecimal?,
    val realtime: Boolean,
    val time: Instant,
    val day: LocalDate?,
) {
    /** 전 거래일 종가 대비 소수 비율. */
    val changeRate: BigDecimal? = previousClose?.let { changeRate(price, it) }
}

data class IndexQuote(val name: String, val price: BigDecimal, val changeRate: BigDecimal?)

/** 화면에 떠 있는 동안 시세와 보유 주식을 받아 상태로 내보낸다. */
class Monitor(
    private val toss: TossClient,
    private val stream: TradeStream,
    private val catalog: StockCatalog,
    private val watched: StateFlow<List<Stock>>,
    private val now: () -> Instant = Instant::now,
    // 상태를 한 번에 한 곳에서만 고치도록 병렬로 실행하지 않는다.
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
) {
    /**
     * @property time 체결 시각. 서버가 주지 않으면 null이고 새 체결과 순서를 비교하지 않는다.
     * @property asOf 거래일을 정하는 시각. [time]이 없으면 시세를 받은 때다.
     */
    private class Tick(val price: BigDecimal, val time: Instant?, val asOf: Instant)

    private class Base(val day: LocalDate, val close: BigDecimal?)

    private val _connection = MutableStateFlow<Connection>(Connection.Connecting)
    private val _holdings = MutableStateFlow(Feed<Holdings>())
    private val _indices = MutableStateFlow(Feed<List<IndexQuote>>())
    private val _usdKrw = MutableStateFlow(Feed<BigDecimal>())
    private val _calendars = MutableStateFlow(Country.entries.associateWith { Feed<MarketCalendar>() })

    val connection: StateFlow<Connection> = _connection.asStateFlow()

    /** 계좌가 없으면 조회에 성공해도 값이 null이다. */
    val holdings: StateFlow<Feed<Holdings>> = _holdings.asStateFlow()
    val indices: StateFlow<Feed<List<IndexQuote>>> = _indices.asStateFlow()
    val usdKrw: StateFlow<Feed<BigDecimal>> = _usdKrw.asStateFlow()

    /** 한 시장의 달력을 받지 못해도 다른 시장은 갱신된다. */
    val calendars: StateFlow<Map<Country, Feed<MarketCalendar>>> = _calendars.asStateFlow()

    private val tracked = MutableStateFlow<Map<String, Country>>(emptyMap())
    private val ticks = MutableStateFlow<Map<String, Tick>>(emptyMap())
    private val bases = MutableStateFlow<Map<String, Base>>(emptyMap())
    private val indexBases = mutableMapOf<String, Base>()

    val chart = Chart(toss, tradingDay = { country, at -> tradingDay(_calendars.value, country, at) })

    val histories = Histories(toss, tracked, ::today)

    val dayCharts = DayCharts(toss, tracked, ::quoteDay, { country, at -> tradingDay(_calendars.value, country, at) }, now)

    val quotes: Flow<Map<String, Quote>> =
        combine(ticks, bases, calendars, tracked, stream.rejected) { ticks, bases, calendars, tracked, rejected ->
            ticks.mapValues { (symbol, tick) ->
                val day = tradingDay(calendars, tracked[symbol], tick.asOf)
                val close = bases[symbol]?.takeIf { it.day == day }?.close
                Quote(tick.price, close, symbol !in rejected, tick.asOf, day)
            }
        }.conflate().flowOn(Dispatchers.Default)

    private val restarts = MutableStateFlow(0)
    private var started = 0

    /** 키가 바뀌었거나 멈춘 뒤 다시 시도할 때 처음부터 다시 받는다. */
    fun restart() = restarts.update { it + 1 }

    /** 화면에 떠 있는 동안 실행하고, 화면에서 벗어나면 취소한다. */
    suspend fun run(): Unit = withContext(dispatcher) {
        restarts.collectLatest { count ->
            if (count != started) {
                started = count
                _holdings.value = Feed()
            }
            try {
                session()
            } catch (e: TossException) {
                _connection.value = Connection.Blocked(e)
            }
        }
    }

    private suspend fun session() {
        _connection.value = Connection.Connecting
        // 전일 봉이 정말 없는 신규 상장인지, 그때만 비어 있었는지 다시 확인한다.
        bases.update { all -> all.filterValues { it.close != null } }
        try {
            coroutineScope {
                launch { trackStocks() }
                launch { stream.run(tracked, ::onTrade) }
                launch { followConnection() }
                launch { chart.run() }
                launch { histories.run() }
                launch { dayCharts.run() }
                launch { loadBases() }
                launch { pollCalendar(Country.KR) { MarketCalendar.kr(toss.krCalendar()) } }
                launch { pollCalendar(Country.US) { MarketCalendar.us(toss.usCalendar()) } }
                launch { poll(_indices::update, 10.seconds) { loadIndices() } }
                launch { poll(_usdKrw::update, 1.minutes) { toss.usdKrw().midRate } }
                launch { pollHoldings() }
                launch {
                    while (true) {
                        retrying { catalog.refresh() }
                        delay(1.hours)
                    }
                }
            }
        } finally {
            // 다시 돌아왔을 때 멈춰 있던 값이 현재 값으로 보이지 않게 한다.
            _connection.value = Connection.Connecting
            _holdings.update { it.copy(fresh = false) }
            _indices.update { it.copy(fresh = false) }
            _usdKrw.update { it.copy(fresh = false) }
            _calendars.update { all -> all.mapValues { it.value.copy(fresh = false) } }
        }
    }

    private suspend fun trackStocks() = combine(watched, _holdings) { watched, holdings ->
        val held = holdings.value?.items.orEmpty().mapNotNull { item -> item.country?.let { item.symbol to it } }
        watched.associate { it.symbol to it.country } + held
    }.collect { tracked.value = it }

    /** 구독 직후에는 스냅샷이 없으므로 구독이 확정될 때마다 REST 현재가로 채운 뒤에 실시간으로 표시한다. */
    private suspend fun followConnection() =
        combine(tracked, stream.state) { stocks, state -> stocks.keys to state }.collectLatest { (symbols, state) ->
            when (state) {
                TradeStream.State.Idle -> _connection.value = Connection.Idle
                TradeStream.State.Disconnected -> _connection.value = Connection.Disconnected
                TradeStream.State.Connecting -> {
                    _connection.value = Connection.Connecting
                    retrying { fillPrices(symbols.toList()) }
                }
                is TradeStream.State.Subscribed -> {
                    retrying { fillPrices(symbols.toList()) }
                    _connection.value = if (symbols.isEmpty()) Connection.Idle else Connection.Live
                }
                is TradeStream.State.Refused -> {
                    _connection.value = Connection.Refused(state.code)
                    retrying { fillPrices(symbols.toList()) }
                }
            }
        }

    private suspend fun fillPrices(symbols: List<String>) {
        for (part in symbols.chunked(TossClient.MAX_SYMBOLS)) fillPart(part)
    }

    /** 없는 종목이 섞이면 묶음 전체가 404이므로, 나눠서 나머지를 받는다. */
    private suspend fun fillPart(symbols: List<String>) {
        val prices = try {
            toss.prices(symbols)
        } catch (e: TossException.Api) {
            if (e.status != 404) throw e
            if (symbols.size > 1) symbols.chunked((symbols.size + 1) / 2).forEach { fillPart(it) }
            return
        }
        ticks.update { old ->
            old + prices.filter { price ->
                // 조회하는 사이 도착한 더 새로운 체결을 덮지 않는다.
                val known = old[price.symbol]?.time
                known == null || price.timestamp != null && price.timestamp.toInstant() > known
            }.associate {
                val time = it.timestamp?.toInstant()
                it.symbol to Tick(it.lastPrice, time, asOf = time ?: now())
            }
        }
    }

    private fun onTrade(trade: TradeStream.Trade) {
        ticks.update { old ->
            val known = old[trade.symbol]?.time
            if (known != null && trade.time < known) old else old + (trade.symbol to Tick(trade.price, trade.time, trade.time))
        }
        chart.onTrade(trade)
        dayCharts.onTrade(trade)
    }

    /** 거래일이 바뀌거나 종목이 늘면 등락률 기준인 전일 종가를 받는다. */
    private suspend fun loadBases() {
        val missing = combine(ticks, bases, _calendars, tracked) { ticks, bases, calendars, tracked ->
            tracked.mapNotNull { (symbol, country) ->
                val day = ticks[symbol]?.let { tradingDay(calendars, country, it.asOf) }
                if (day == null || bases[symbol]?.day == day) null else Triple(symbol, country, day)
            }
        }
        var failures = 0
        while (true) {
            var failed = false
            for (part in missing.first { it.isNotEmpty() }.chunked(CONCURRENT_BASES)) {
                coroutineScope {
                    for ((symbol, country, day) in part) launch {
                        // 한 종목이 계속 실패해도 나머지 종목은 받는다.
                        try {
                            val close = previousClose(symbol, country, day)
                            bases.update { it + (symbol to Base(day, close)) }
                        } catch (e: TossException) {
                            if (e.isPermanent) throw e
                            failed = true
                        }
                    }
                }
            }
            if (failed) delay(backoff(failures++)) else failures = 0
        }
    }

    private suspend fun previousClose(symbol: String, country: Country, day: LocalDate): BigDecimal? = try {
        previousClose(toss.candles(symbol, "1d", BASE_CANDLES).candles, country, day)
    } catch (e: TossException.Api) {
        if (e.status == 404) null else throw e
    }

    /** 지금을 덮는 달력이 없으면 null이고, 그동안 등락률은 비운다. */
    private fun tradingDay(
        calendars: Map<Country, Feed<MarketCalendar>>,
        country: Country?,
        at: Instant,
    ): LocalDate? = calendars[country]?.value?.takeIf { it.covers(now()) }?.tradingDay(at)

    /** 지금의 거래일. 지금을 덮는 달력이 없으면 null. */
    fun today(country: Country): DayState? {
        val at = now()
        val calendar = _calendars.value.getValue(country).value?.takeIf { it.covers(at) } ?: return null
        val day = calendar.tradingDay(at)
        return DayState(day, calendar.isFinished(day, at))
    }

    /** [symbol]의 시세가 속한 거래일. 시세나 달력이 없으면 null. */
    private fun quoteDay(symbol: String, country: Country): DayState? {
        val at = now()
        val calendar = _calendars.value.getValue(country).value?.takeIf { it.covers(at) } ?: return null
        val day = calendar.tradingDay(ticks.value[symbol]?.asOf ?: return null)
        return DayState(day, calendar.isFinished(day, at))
    }

    private suspend fun pollCalendar(country: Country, load: suspend () -> MarketCalendar) =
        poll({ change -> _calendars.update { it + (country to change(it.getValue(country))) } }, 1.hours, load)

    private suspend fun loadIndices(): List<IndexQuote> {
        // 달력을 받지 못해도 지수는 등락률 없이 보인다.
        val calendar = withTimeoutOrNull(5.seconds) {
            _calendars.mapNotNull { it.getValue(Country.KR).value }.first { it.covers(now()) }
        }
        val prices = toss.indexPrices(INDICES.keys.toList()).associateBy { it.symbol }
        return INDICES.mapNotNull { (symbol, name) ->
            val price = prices[symbol] ?: return@mapNotNull null
            // 장외에는 시각이 없을 수 있다. 그때는 지금까지 마지막으로 시작한 거래일의 값이다.
            val day = calendar?.tradingDay(price.timestamp?.toInstant() ?: now())
            val close = day?.let {
                val base = indexBases[symbol]?.takeIf { it.day == day }
                    ?: Base(day, previousClose(toss.indexDailyCandles(symbol, BASE_CANDLES), Country.KR, day))
                        // 지수에는 늘 전일 봉이 있으므로 없으면 다음 조회 때 다시 받는다.
                        .also { if (it.close != null) indexBases[symbol] = it }
                base.close
            }
            IndexQuote(name, price.lastPrice, close?.let { changeRate(price.lastPrice, it) })
        }
    }

    private suspend fun pollHoldings() {
        val account = retrying({ e -> _holdings.update { it.failed(e) } }) { toss.accounts() }.firstOrNull()
        if (account == null) {
            _holdings.value = Feed(fresh = true)
        } else {
            poll(_holdings::update, 10.seconds) { toss.holdings(account.accountSeq) }
        }
    }

    /** [update]는 값을 담은 상태를 고치는 함수다. */
    private suspend fun <T : Any> poll(
        update: ((Feed<T>) -> Feed<T>) -> Unit,
        interval: Duration,
        load: suspend () -> T,
    ) {
        while (true) {
            val value = retrying(onFailure = { e -> update { it.failed(e) } }, load)
            update { Feed(value, fresh = true) }
            delay(interval)
        }
    }

    private companion object {
        val INDICES = mapOf("KOSPI" to "코스피", "KOSDAQ" to "코스닥")

        /** 기준일의 봉이 아직 없거나 이미 있어도 전일 봉이 들어온다. */
        const val BASE_CANDLES = 3
        const val CONCURRENT_BASES = 10
    }
}
