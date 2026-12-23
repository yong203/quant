package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.TossClient
import io.github.yong203.quant.toss.TossException
import io.github.yong203.quant.toss.TradeStream
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChartTarget(val symbol: String, val country: Country, val interval: ChartInterval)

/**
 * @property target [bars]가 어느 종목과 봉 단위의 것인지.
 * @property bars 오래된 순서.
 * @property loaded 한 번이라도 받았는지. 받았는데 [bars]가 비어 있으면 봉이 없는 종목이다.
 * @property older 더 오래된 봉을 받을 때 쓸 값. 끝까지 받았으면 null.
 * @property fresh 최신 봉을 계속 다시 조회하고 있는지.
 */
data class ChartState(
    val target: ChartTarget? = null,
    val bars: List<Bar> = emptyList(),
    val loaded: Boolean = false,
    val older: String? = null,
    val fresh: Boolean = false,
    val error: TossException? = null,
    val olderError: TossException? = null,
)

/**
 * 고른 종목 하나의 봉을 받아 이어 붙인다.
 * [run]과 [onTrade]는 [Monitor]의 한 dispatcher에서만 부르고, [select]와 [loadOlder]는 어디서든 부를 수 있다.
 *
 * @param tradingDay 체결이 속한 거래일. 달력이 없어 알 수 없으면 null.
 */
class Chart(
    private val toss: TossClient,
    private val tradingDay: (Country, Instant) -> LocalDate?,
    private val refreshEvery: Duration = 10.seconds,
) {
    private class Page(val bars: List<Bar>, val older: String?)

    private class PricedKey(val key: Long, val price: BigDecimal)

    private val target = MutableStateFlow<ChartTarget?>(null)
    private val olderWanted = MutableStateFlow(false)
    private val _state = MutableStateFlow(ChartState())
    val state: StateFlow<ChartState> = _state.asStateFlow()

    /** REST로 받은 가장 최신 봉. 그 뒤의 봉은 체결로 만든 것이다. */
    private var confirmed: Long? = null

    /** 최신 봉부터 새로 받은 횟수. 그 전에 요청한 과거 봉은 이어 붙이지 않는다. */
    private var reloads = 0

    /** 조회를 보낸 뒤 도착한 체결. 응답에는 빠져 있을 수 있어 응답 위에 다시 적용한다. */
    private var tradesInFlight = mutableListOf<PricedKey>()

    fun select(target: ChartTarget?) {
        this.target.value = target
    }

    fun loadOlder() {
        olderWanted.value = true
    }

    /** 취소될 때까지 고른 종목의 봉을 갱신한다. 다시 실행하면 갖고 있던 봉에 빈 구간을 이어 채운다. */
    suspend fun run() {
        try {
            // 대상이 바뀌면 이전 대상의 조회를 취소하고 끝난 뒤에 시작하므로 늦은 응답이 섞이지 않는다.
            target.collectLatest { target ->
                if (target != _state.value.target) {
                    olderWanted.value = false
                    confirmed = null
                    _state.value = ChartState(target)
                }
                if (target != null) follow(target)
            }
        } finally {
            _state.update { it.copy(fresh = false) }
        }
    }

    fun onTrade(trade: TradeStream.Trade) {
        val target = _state.value.target?.takeIf { it.symbol == trade.symbol } ?: return
        val key = when (target.interval) {
            ChartInterval.DAY -> tradingDay(target.country, trade.time)?.toEpochDay()
            ChartInterval.MINUTE -> minuteKey(trade.time)
        } ?: return
        tradesInFlight += PricedKey(key, trade.price)
        _state.update { if (it.loaded) it.copy(bars = applyTrade(it.bars, key, trade.price)) else it }
    }

    private suspend fun follow(target: ChartTarget): Unit = coroutineScope {
        launch {
            while (true) {
                retrying(onFailure = { e -> _state.update { it.copy(fresh = false, error = e) } }) { refresh(target) }
                tradesInFlight.clear()
                delay(refreshEvery)
            }
        }
        launch {
            while (true) {
                olderWanted.first { it }
                retrying(onFailure = { e -> _state.update { it.copy(olderError = e) } }) { prependOlder(target) }
                olderWanted.value = false
            }
        }
    }

    private suspend fun refresh(target: ChartTarget) {
        tradesInFlight.clear()
        val known = confirmed
        val latest = if (known == null) null else fetchBackTo(target, known)
        if (latest != null) {
            show(mergeBars(_state.value.bars, latest), latest, _state.value.older)
        } else {
            val page = fetch(target, TossClient.MAX_CANDLES)
            reloads++
            _state.update { it.copy(olderError = null) }
            show(page.bars, page.bars, page.older)
        }
    }

    private fun show(bars: List<Bar>, fetched: List<Bar>, older: String?) {
        confirmed = fetched.lastOrNull()?.key
        _state.update { old ->
            old.copy(
                bars = tradesInFlight.fold(bars) { result, trade -> applyTrade(result, trade.key, trade.price) },
                loaded = true,
                older = older,
                fresh = true,
                error = null,
            )
        }
    }

    /**
     * 최신 봉부터 이미 받은 봉 [known]과 이어질 때까지 받는다.
     * 지난 봉이 바뀌었는지 비교하도록 [known]보다 앞선 봉이 하나는 들어올 때까지 받는다. 신규 상장처럼 앞선 봉이 없으면 [known]까지다.
     * 너무 오래 비었거나 지난 봉이 바뀌어 이어 붙일 수 없으면 null.
     */
    private suspend fun fetchBackTo(target: ChartTarget, known: Long): List<Bar>? {
        var page = fetch(target, RECENT_CANDLES)
        var bars = page.bars
        repeat(MAX_GAP_PAGES) {
            val first = bars.firstOrNull() ?: return null
            if (first.key < known) return bars.takeUnless { isRewritten(target, it, known) }
            val older = page.older
                ?: return bars.takeIf { first.key == known && _state.value.bars.first().key == known }
            page = fetch(target, TossClient.MAX_CANDLES, older)
            bars = prependBars(page.bars, bars)
        }
        return bars.takeIf { it.first().key < known && !isRewritten(target, it, known) }
    }

    /** 액면분할처럼 수정주가가 바뀌면 끝난 일봉의 값이 달라진다. 옛 봉에 이어 붙이면 가격이 어긋난다. */
    private fun isRewritten(target: ChartTarget, fetched: List<Bar>, known: Long): Boolean {
        if (target.interval != ChartInterval.DAY) return false
        val finished = fetched.filter { it.key < known }.associateBy { it.key }
        return _state.value.bars.takeLast(fetched.size + 1).any { old ->
            finished[old.key]?.let { it.close.compareTo(old.close) != 0 } == true
        }
    }

    private suspend fun prependOlder(target: ChartTarget) {
        while (true) {
            val cursor = _state.value.older ?: return
            val asked = reloads
            val page = fetch(target, TossClient.MAX_CANDLES, cursor)
            // 받는 사이 최신 봉부터 새로 받았으면 가격 기준이나 이어질 자리가 달라졌으므로 버리고 새 위치에서 받는다.
            if (reloads != asked) continue
            _state.update { old ->
                old.copy(bars = prependBars(page.bars, old.bars), older = page.older, olderError = null)
            }
            return
        }
    }

    private suspend fun fetch(target: ChartTarget, count: Int, before: String? = null): Page {
        val page = toss.candles(target.symbol, target.interval.code, count, before)
        val bars = page.candles.map { it.toBar(target.interval, target.country) }.distinctBy { it.key }
        // 다음 위치가 요청한 위치 그대로면 더 받을 것이 없다.
        return Page(bars.sortedBy { it.key }, page.nextBefore.takeUnless { it == before })
    }

    private companion object {
        const val RECENT_CANDLES = 5
        const val MAX_GAP_PAGES = 5
    }
}
