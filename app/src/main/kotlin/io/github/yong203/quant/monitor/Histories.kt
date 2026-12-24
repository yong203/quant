package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.InvestorRecord
import io.github.yong203.quant.toss.TossClient
import io.github.yong203.quant.toss.TossException
import io.github.yong203.quant.toss.TrendPage
import io.github.yong203.quant.toss.backoff
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** @property finished 거래일 [date]의 장이 모두 끝났는지. */
data class DayState(val date: LocalDate, val finished: Boolean)

/**
 * 카드에 쓸 종목별 일별 기록을 한 번에 하나씩 차례로 받는다. 일봉과 나머지는 호출 한도가 따로라 함께 받는다.
 * [run]은 [Monitor]의 한 dispatcher에서만 부르고, [show]는 어디서든 부를 수 있다.
 *
 * @param today 지금의 거래일. 달력이 없어 알 수 없으면 null이고 그 시장은 받지 않는다.
 * @param spacing 조회 사이의 간격. 초당 5번을 넘지 않아 일봉은 한도의 1/4, 나머지는 절반까지만 쓴다.
 * @param rareRefresh 장중에 바뀌지 않는 기록의 간격.
 */
class Histories(
    private val toss: TossClient,
    private val today: (Country) -> DayState?,
    private val spacing: Duration = 200.milliseconds,
    private val openRefresh: Duration = 1.minutes,
    private val closedRefresh: Duration = 10.minutes,
    private val rareRefresh: Duration = 30.minutes,
) {
    private data class Turn(val symbol: String, val source: Source)

    private data class Wanted(val stocks: Map<String, Country> = emptyMap(), val sources: Set<Source> = emptySet()) {
        val isEmpty get() = stocks.isEmpty() || sources.isEmpty()

        operator fun contains(turn: Turn) = turn.symbol in stocks && turn.source in sources
    }

    private class Next(val at: TimeMark, val failures: Int)

    /** 오래된 순서의 기록과 그보다 오래된 기록을 받을 때 쓸 값. */
    private class Page<T>(val items: List<T>, val older: String?)

    /** @property rewritten 지난 기록이 바뀌어 처음부터 새로 받아야 하는지. */
    private class Loader<T : Keyed>(
        val rewritten: (known: List<T>, recent: List<T>) -> Boolean = { _, _ -> false },
        val load: suspend (count: Int, from: String?) -> Page<T>,
    )

    private val wanted = MutableStateFlow(Wanted())
    private val _state = MutableStateFlow<Map<String, History>>(emptyMap())
    val state: StateFlow<Map<String, History>> = _state.asStateFlow()

    /** 카드에 보이는 [stocks]의 [sources]만 받는다. 한쪽이라도 비어 있으면 아무것도 받지 않는다. */
    fun show(stocks: Map<String, Country>, sources: Collection<Source>) {
        wanted.value = Wanted(stocks, sources.toSet())
    }

    suspend fun run(): Unit = wanted.map { !it.isEmpty }.distinctUntilChanged().collectLatest { shown ->
        if (!shown) return@collectLatest
        try {
            coroutineScope {
                launch { follow(listOf(Source.BARS)) }
                launch { follow(Source.entries - Source.BARS) }
            }
        } finally {
            _state.update { all -> all.mapValues { it.value.stopped { true } } }
        }
    }

    /** [sources] 가운데 보이는 것을 종목마다 돌아가며 받는다. 한 바퀴에 하나씩만 이어 받아 모든 카드의 짧은 기간이 먼저 나온다. */
    private suspend fun follow(sources: List<Source>) {
        val next = mutableMapOf<Turn, Next>()
        while (true) {
            // 다시 켜면 간격을 기다리지 않고 받는다.
            val hidden = next.keys.filter { it !in wanted.value }.toSet()
            if (hidden.isNotEmpty()) {
                next -= hidden
                _state.update { all -> all.mapValues { (symbol, history) -> history.stopped { Turn(symbol, it) in hidden } } }
            }
            var idle = true
            for ((symbol, country) in wanted.value.stocks) for (source in sources) {
                val turn = Turn(symbol, source)
                if (turn !in wanted.value || !source.covers(country)) continue
                val day = today(country) ?: continue
                val known = _state.value[symbol]?.get(source)?.value
                if (!isDue(next[turn], known, day)) continue
                idle = false
                // 이어 받을 것이 남았거나 방금 이어 받았으면 다음 차례에 바로 잇거나 최근 값을 확인한다.
                val paging = known != null && known.day == day.date && known.older != null
                val error = refresh(symbol, country, source, day)
                val failures = if (error == null) 0 else (next[turn]?.failures ?: 0) + 1
                val pause = when {
                    error != null -> backoff(failures - 1)
                    paging || _state.value.getValue(symbol)[source].value!!.older != null -> Duration.ZERO
                    !source.live -> rareRefresh
                    day.finished -> closedRefresh
                    else -> openRefresh
                }
                next[turn] = Next(TimeSource.Monotonic.markNow() + pause, failures)
                delay(spacing)
            }
            if (idle) delay(IDLE)
        }
    }

    /** 장이 끝나거나 거래일이 바뀌면 간격을 기다리지 않는다. */
    private fun isDue(next: Next?, known: Daily<*>?, day: DayState): Boolean =
        next == null || next.at.hasPassedNow() || next.failures == 0 && known != null && known.state != day

    private suspend fun refresh(symbol: String, country: Country, source: Source, day: DayState): TossException? {
        val old = _state.value[symbol] ?: History()
        return if (source == Source.BARS) {
            receive(old.bars, barLoader(symbol, country), day) { feed -> update(symbol) { it.copy(bars = feed) } }
        } else {
            receive(old.trends[source] ?: Feed(), trendLoader(symbol, source, day), day) { feed ->
                update(symbol) { it.copy(trends = it.trends + (source to feed)) }
            }
        }
    }

    private fun update(symbol: String, change: (History) -> History) =
        _state.update { it + (symbol to change(it[symbol] ?: History())) }

    /**
     * 한 번 조회해 [save]한다. 실패는 돌려주기만 하고 다른 종목과 다른 기록은 계속 받는다.
     * 다시 해도 안 되는 오류는 던진다.
     */
    private suspend fun <T : Keyed> receive(
        old: Feed<Daily<T>>,
        loader: Loader<T>,
        day: DayState,
        save: (Feed<Daily<T>>) -> Unit,
    ): TossException? {
        val known = old.value?.takeIf { it.day == day.date }
        try {
            if (known?.older != null) {
                // 최근 값은 확인하지 않으므로 끝났는지와 fresh는 그대로 둔다.
                val page = loader.load(DAYS - known.items.size, known.older)
                val items = join(page.items, known.items)
                save(Feed(Daily(known.day, known.finished, items, page.olderFor(items.size)), old.fresh))
            } else {
                save(Feed(latest(known?.items.orEmpty(), loader, day), fresh = true))
            }
        } catch (e: TossException) {
            if (e.isPermanent) throw e
            save(old.failed(e))
            return e
        }
        return null
    }

    /** 같은 거래일이면 최근 것만 받아 잇고, 처음이거나 지난 기록이 바뀌었으면 처음부터 받는다. */
    private suspend fun <T : Keyed> latest(known: List<T>, loader: Loader<T>, day: DayState): Daily<T> {
        if (known.isNotEmpty()) {
            val recent = loader.load(RECENT_DAYS, null).items
            if (!loader.rewritten(known, recent)) return Daily(day.date, day.finished, join(known, recent))
        }
        val page = loader.load(DAYS, null)
        return Daily(day.date, day.finished, page.items, page.olderFor(page.items.size))
    }

    /** 모두 [size]개가 모였을 때 더 받아야 하면 그 위치. */
    private fun Page<*>.olderFor(size: Int) = older.takeIf { size < DAYS && items.isNotEmpty() }

    /** 겹치는 날은 [newer]의 것을 쓴다. */
    private fun <T : Keyed> join(older: List<T>, newer: List<T>): List<T> {
        val first = newer.firstOrNull()?.key ?: return older
        return older.filter { it.key < first } + newer
    }

    /** 다음 위치 [older]가 요청한 위치 [from] 그대로면 더 받을 것이 없다. */
    private fun <T : Keyed> page(items: List<T>, older: String?, from: String?) =
        Page(items.distinctBy { it.key }.sortedBy { it.key }, older.takeUnless { it == from })

    /** 수정주가가 바뀌어 지난 종가가 달라졌으면 모두 새로 받는다. */
    private fun barLoader(symbol: String, country: Country) = Loader<Bar>(
        rewritten = { known, recent ->
            val closes = known.dropLast(1).associate { it.key to it.close }
            recent.any { bar -> closes[bar.key]?.let { it.compareTo(bar.close) != 0 } == true }
        },
    ) { count, before ->
        toss.bars(symbol, country, ChartInterval.DAY, count.coerceAtMost(TossClient.MAX_CANDLES), before)
            .let { Page(it.bars, it.older) }
    }

    private fun trendLoader(symbol: String, source: Source, day: DayState) = Loader<TrendDay> { count, until ->
        val size = count.coerceAtMost(TossClient.MAX_TREND_RECORDS)
        when (source) {
            Source.INVESTORS -> toss.investorTrading(symbol, size, until).toPage(until, ::investorDay)
            Source.PROGRAM -> toss.programTrades(symbol, size, until).toPage(until) {
                TrendDay(
                    key = it.date.toEpochDay(),
                    values = mapOf(Measure.PROGRAM to it.arbitrage.netBuyVolume + it.nonArbitrage.netBuyVolume),
                    confirmed = it.date != day.date || day.finished,
                )
            }
            Source.SHORT_SELLING -> toss.shortSelling(symbol, size, until).toPage(until) {
                TrendDay(it.date.toEpochDay(), mapOf(Measure.SHORT_SELLING to it.shortSellingVolumeRate))
            }
            Source.CREDIT -> toss.creditTrades(symbol, size, until).toPage(until) {
                TrendDay(it.date.toEpochDay(), mapOf(Measure.CREDIT to it.marginLoan?.balanceRate))
            }
            Source.BARS -> error("일봉은 barLoader로 받는다")
        }
    }

    private fun <R> TrendPage<R>.toPage(until: String?, convert: (R) -> TrendDay) =
        page(records.map(convert), nextUntil, until)

    private fun investorDay(record: InvestorRecord) = TrendDay(
        key = record.date.toEpochDay(),
        values = mapOf(
            Measure.INDIVIDUAL to record.individual?.netBuyVolume,
            Measure.FOREIGNER to record.foreigner.netBuyVolume,
            Measure.INSTITUTION to record.institution.netBuyVolume,
            Measure.PENSION to record.institution.breakdown?.pensionFund?.netBuyVolume,
            Measure.FOREIGN_HOLDING to record.foreignerHolding?.holdingRate,
        ),
        volume = totalVolume(record),
        confirmed = record.individual != null,
    )

    /** 매수 수량을 모두 더하면 그날 거래량이다. 빠진 분류가 있으면 알 수 없다. */
    private fun totalVolume(record: InvestorRecord): BigDecimal? {
        val individual = record.individual ?: return null
        val other = record.otherCorporation ?: return null
        return individual.buyVolume + record.foreigner.buyVolume + record.institution.buyVolume + other.buyVolume
    }

    private companion object {
        /** 오늘과 마지막 완료일을 빼고도 240거래일이 남고, 기록이 빠진 날이 있어도 채울 여유가 있다. */
        const val DAYS = 260
        const val RECENT_DAYS = 5
        val IDLE = 1.seconds
    }
}
