package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.TossClient
import io.github.yong203.quant.toss.TossException
import io.github.yong203.quant.toss.TradeStream
import io.github.yong203.quant.toss.backoff
import java.time.Instant
import java.time.LocalDate
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 한 종목의 한 거래일 1분봉.
 *
 * @property bars 오래된 순서. [day]의 것만 있다.
 * @property confirmed REST로 받은 가장 최신 봉. 아직 받지 못했거나 그날의 봉이 없으면 null.
 * @property older 그날의 더 오래된 봉을 받을 때 쓸 값. 첫 체결까지 받았으면 null.
 * @property ended 다음 거래일의 봉이 나와 [day]에 새로 생길 봉이 없는지.
 * @property fresh 최신 봉을 계속 다시 조회하고 있는지.
 */
class DayChart(
    val day: LocalDate,
    val bars: List<Bar> = emptyList(),
    val confirmed: Long? = null,
    val older: String? = null,
    val ended: Boolean = false,
    val fresh: Boolean = false,
) {
    fun with(bars: List<Bar> = this.bars, older: String? = this.older, fresh: Boolean = this.fresh) =
        DayChart(day, bars, confirmed, older, ended, fresh)

    /** [time]의 체결이 속한 봉까지. 현재가가 멈춘 종목에 그보다 새로운 봉을 섞지 않는다. */
    fun barsUntil(time: Instant): List<Bar> = bars.subList(0, bars.positionOf(minuteKey(time) + 1))
}

/**
 * 시세 화면에 그릴 모든 종목의 당일 1분봉을 받는다. 그날 전체를 받은 뒤에는 새로 생긴 봉만 받고, 그 사이는 체결로 움직인다.
 * [run]과 [onTrade]는 [Monitor]의 한 dispatcher에서만 부르고, [show]는 어디서든 부를 수 있다.
 *
 * @param quoteDay 화면의 현재가가 속한 거래일. 알 수 없으면 null이고 그 종목은 받지 않는다.
 * @param tradingDay 봉과 체결이 속한 거래일. 달력이 없어 알 수 없으면 null.
 * @param spacing 조회 사이의 간격. 초당 10번을 넘지 않아 한도의 절반까지만 쓴다.
 */
class DayCharts(
    private val toss: TossClient,
    private val stocks: StateFlow<Map<String, Country>>,
    private val quoteDay: (String, Country) -> DayState?,
    private val tradingDay: (Country, Instant) -> LocalDate?,
    private val now: () -> Instant,
    private val spacing: Duration = 100.milliseconds,
    private val openRefresh: Duration = 1.minutes,
    private val closedRefresh: Duration = 10.minutes,
    private val idle: Duration = 1.seconds,
) {
    private val shown = MutableStateFlow(false)
    private val _state = MutableStateFlow<Map<String, DayChart>>(emptyMap())
    val state: StateFlow<Map<String, DayChart>> = _state.asStateFlow()

    /** 기다린 순서대로 보내므로 모든 종목의 첫 묶음을 받은 뒤에 다음 묶음을 받는다. */
    private val turn = Mutex()

    fun show(shown: Boolean) {
        this.shown.value = shown
    }

    suspend fun run(): Unit = shown.collectLatest { shown ->
        if (!shown) return@collectLatest
        try {
            stocks.collectLatest { stocks ->
                _state.update { all -> all.filterKeys { it in stocks } }
                // 종목마다 따로 돌아 한 종목이 느리거나 실패해도 나머지는 계속 받는다.
                coroutineScope { for ((symbol, country) in stocks) launch { follow(symbol, country) } }
            }
        } finally {
            _state.update { all -> all.mapValues { it.value.with(fresh = false) } }
        }
    }

    fun onTrade(trade: TradeStream.Trade) {
        if (!shown.value) return
        val day = stocks.value[trade.symbol]?.let { tradingDay(it, trade.time) } ?: return
        edit(trade.symbol, day) { it.with(bars = applyTrade(it.bars, minuteKey(trade.time), trade.price)) }
    }

    private suspend fun follow(symbol: String, country: Country) {
        var day: DayState? = null
        val recent = Schedule()
        val older = Schedule()
        while (true) {
            val current = quoteDay(symbol, country)
            // 장이 끝나거나 거래일이 바뀌면 간격을 기다리지 않는다.
            if (current != day) recent.restart()
            day = current
            when {
                current == null -> delay(idle)
                recent.isDue -> {
                    val error = attempt { loadRecent(symbol, country, current.date) }
                    if (error == null) {
                        recent.succeeded(if (current.finished) closedRefresh else openRefresh)
                    } else {
                        edit(symbol, current.date) { it.with(fresh = false) }
                        recent.failed()
                    }
                }
                // 이전 묶음이 실패해도 최근 봉은 제때 갱신되므로 fresh는 그대로 둔다.
                older.isDue && known(symbol, current.date)?.older != null ->
                    if (attempt { loadOlder(symbol, country, current.date) } == null) older.succeeded(Duration.ZERO) else older.failed()
                else -> delay(idle)
            }
        }
    }

    /** 다음에 조회할 때. 거듭 실패하면 간격을 늘린다. */
    private class Schedule {
        private var next = TimeSource.Monotonic.markNow()
        private var failures = 0
        val isDue get() = next.hasPassedNow()

        fun restart() = succeeded(Duration.ZERO)

        fun succeeded(pause: Duration) {
            failures = 0
            next = TimeSource.Monotonic.markNow() + pause
        }

        fun failed() {
            next = TimeSource.Monotonic.markNow() + backoff(failures++)
        }
    }

    /** 실패는 돌려주고, 다시 해도 안 되는 오류는 던진다. */
    private suspend fun attempt(load: suspend () -> Unit): TossException? = try {
        load()
        null
    } catch (e: TossException) {
        if (e.isPermanent) throw e
        e
    }

    private suspend fun fetch(symbol: String, country: Country, count: Int, before: String? = null): BarPage {
        turn.withLock { delay(spacing) }
        return toss.bars(symbol, country, ChartInterval.MINUTE, count, before)
    }

    /**
     * 처음이면 최근 한 묶음만 받아 바로 보이고, 그 뒤에는 마지막으로 받은 봉과 이어질 때까지 받아 한 번에 합친다.
     * 오래 비어 여러 묶음을 받는 동안에는 갖고 있던 봉을 그대로 둔다.
     * 현재가가 지난 거래일에 멈췄으면 그 뒤 거래일의 봉을 지나 [day]의 봉이 나올 때까지 받고, 그 뒤로는 다시 받지 않는다.
     */
    private suspend fun loadRecent(symbol: String, country: Country, day: LocalDate) {
        val known = known(symbol, day)
        if (known?.ended == true) {
            edit(symbol, day) { it.with(fresh = true) }
            return
        }
        val confirmed = known?.confirmed
        // 마지막으로 받은 봉은 받을 때 진행 중이었으므로 다시 받는다.
        val count = if (confirmed == null) TossClient.MAX_CANDLES.toLong() else minuteKey(now()) - confirmed + 1 + SPARE_BARS
        var page = fetch(symbol, country, count.coerceIn(1L + SPARE_BARS, TossClient.MAX_CANDLES.toLong()).toInt())
        var bars = page.of(day, country)
        var older = page.olderIn(day, country)
        var ended = page.reachesPast(day, country)
        while (older != null && (if (confirmed == null) bars.isEmpty() else page.bars.first().key > confirmed)) {
            page = fetch(symbol, country, TossClient.MAX_CANDLES, older)
            bars = prependBars(page.of(day, country), bars)
            older = page.olderIn(day, country)
            ended = ended || page.reachesPast(day, country)
        }
        edit(symbol, day) { old ->
            DayChart(
                day = day,
                bars = mergeBars(old.bars, bars.keepingTrades(old.bars)),
                confirmed = bars.lastOrNull()?.key ?: confirmed,
                older = if (confirmed == null) older else old.older,
                ended = ended,
                fresh = true,
            )
        }
    }

    /** 그날의 첫 체결 쪽으로 한 묶음 더 받는다. */
    private suspend fun loadOlder(symbol: String, country: Country, day: LocalDate) {
        val page = fetch(symbol, country, TossClient.MAX_CANDLES, known(symbol, day)?.older ?: return)
        edit(symbol, day) { it.with(bars = prependBars(page.of(day, country), it.bars), older = page.olderIn(day, country)) }
    }

    private fun known(symbol: String, day: LocalDate) = _state.value[symbol]?.takeIf { it.day == day }

    /** 조회하는 사이 도착한 체결의 고가와 저가를 마지막 봉에 남긴다. */
    private fun List<Bar>.keepingTrades(known: List<Bar>): List<Bar> {
        val last = lastOrNull() ?: return this
        val traded = known.getOrNull(known.positionOf(last.key))?.takeIf { it.key == last.key } ?: return this
        return dropLast(1) + last.copy(high = last.high.max(traded.high), low = last.low.min(traded.low))
    }

    /** [day]가 이미 지난 거래일이면 고치지 않고, 새 거래일이면 전날 봉을 버린다. */
    private fun edit(symbol: String, day: LocalDate, change: (DayChart) -> DayChart) = _state.update { all ->
        val old = all[symbol]
        if (old != null && old.day > day) all else all + (symbol to change(old?.takeIf { it.day == day } ?: DayChart(day)))
    }

    private fun BarPage.of(day: LocalDate, country: Country) = bars.filter { tradingDay(country, it.minuteStart()) == day }

    /** 전 거래일의 봉까지 받았으면 [day]의 첫 체결까지 받은 것이다. 다음 거래일의 봉만 있으면 [day]의 봉은 더 앞에 있다. */
    private fun BarPage.olderIn(day: LocalDate, country: Country) = older.takeIf {
        bars.isNotEmpty() && bars.all { bar -> tradingDay(country, bar.minuteStart()).let { it != null && it >= day } }
    }

    private fun BarPage.reachesPast(day: LocalDate, country: Country) =
        bars.any { bar -> tradingDay(country, bar.minuteStart()).let { it != null && it > day } }

    private companion object {
        /** 조회하는 사이 분이 넘어가거나 기기 시계가 조금 느려도 한 번에 이어지게 더 받는 봉 수. */
        const val SPARE_BARS = 3
    }
}
