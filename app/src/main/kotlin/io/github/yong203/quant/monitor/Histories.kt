package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.InvestorRecord
import io.github.yong203.quant.toss.TossClient
import io.github.yong203.quant.toss.TossException
import io.github.yong203.quant.toss.backoff
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update

/** @property finished 거래일 [date]의 장이 모두 끝났는지. */
data class DayState(val date: LocalDate, val finished: Boolean)

/**
 * 카드에 쓸 종목별 일별 기록을 한 종목씩 차례로 받는다.
 * [run]은 [Monitor]의 한 dispatcher에서만 부르고, [show]는 어디서든 부를 수 있다.
 *
 * @param today 지금의 거래일. 달력이 없어 알 수 없으면 null이고 그 시장은 받지 않는다.
 * @param spacing 종목 사이의 간격. 차트와 등락률이 쓸 호출 한도를 남긴다.
 */
class Histories(
    private val toss: TossClient,
    private val stocks: StateFlow<Map<String, Country>>,
    private val today: (Country) -> DayState?,
    private val spacing: Duration = 200.milliseconds,
    private val openRefresh: Duration = 1.minutes,
    private val closedRefresh: Duration = 10.minutes,
) {
    private class Next(val at: TimeMark, val failures: Int)

    private val shown = MutableStateFlow(false)
    private val _state = MutableStateFlow<Map<String, Feed<History>>>(emptyMap())
    val state: StateFlow<Map<String, Feed<History>>> = _state.asStateFlow()

    /** 카드 화면이 보이는 동안만 받는다. */
    fun show(visible: Boolean) {
        shown.value = visible
    }

    suspend fun run(): Unit = shown.collectLatest { if (it) follow() }

    private suspend fun follow() {
        val next = mutableMapOf<String, Next>()
        try {
            while (true) {
                var idle = true
                for ((symbol, country) in stocks.value) {
                    val day = today(country) ?: continue
                    if (!isDue(next[symbol], _state.value[symbol]?.value, day)) continue
                    idle = false
                    // 이어 받을 것이 남았거나 방금 이어 받았으면 다음 차례에 바로 잇거나 최근 값을 확인한다.
                    val paging = _state.value[symbol]?.value?.let { it.day == day.date && !it.complete } == true
                    val error = refresh(symbol, country, day)
                    val failures = if (error == null) 0 else (next[symbol]?.failures ?: 0) + 1
                    val pause = when {
                        error != null -> backoff(failures - 1)
                        paging || !_state.value.getValue(symbol).value!!.complete -> Duration.ZERO
                        day.finished -> closedRefresh
                        else -> openRefresh
                    }
                    next[symbol] = Next(TimeSource.Monotonic.markNow() + pause, failures)
                    delay(spacing)
                }
                if (idle) delay(IDLE)
            }
        } finally {
            _state.update { all -> all.mapValues { it.value.copy(fresh = false) } }
        }
    }

    /** 장이 끝나거나 거래일이 바뀌면 간격을 기다리지 않는다. */
    private fun isDue(next: Next?, known: History?, day: DayState): Boolean =
        next == null || next.at.hasPassedNow() || next.failures == 0 && known != null && known.state != day

    /**
     * 봉과 투자자별 기록을 한 번씩만 조회한다. 모든 종목의 짧은 기간을 먼저 보이고 호출 한도를 고르게 쓰도록 나머지는 다음 차례에 잇는다.
     * 한 종목의 실패는 돌려주기만 하고 다른 종목은 계속 받는다. 다시 해도 안 되는 오류는 던진다.
     */
    private suspend fun refresh(symbol: String, country: Country, day: DayState): TossException? {
        val old = _state.value[symbol]
        val known = old?.value?.takeIf { it.day == day.date }
        if (known != null && !known.complete) return extend(symbol, country, known, old.fresh)
        val bars = try {
            fetchBars(symbol, country, known?.bars)
        } catch (e: TossException) {
            return failed(symbol, old?.value, e)
        }
        val flows = if (country == Country.KR) {
            try {
                fetchFlows(symbol, known?.flows)
            } catch (e: TossException) {
                // 가격과 거래량은 받은 값으로 보인다.
                val partial = History(day.date, day.finished, bars.items, known?.flows.orEmpty(), bars.older)
                return failed(symbol, partial, e)
            }
        } else {
            null
        }
        received(symbol, History(day.date, day.finished, bars.items, flows?.items, bars.older, flows?.older), fresh = true)
        return null
    }

    /** 더 오래된 기록을 한 번 이어 받는다. 최근 값은 확인하지 않으므로 [History.finished]와 [fresh]는 그대로 둔다. */
    private suspend fun extend(symbol: String, country: Country, known: History, fresh: Boolean): TossException? {
        var history = known
        try {
            known.olderBars?.let { before ->
                val page = barPage(symbol, country, DAYS - known.bars.size, before)
                val bars = prependBars(page.items, known.bars)
                history = History(known.day, known.finished, bars, known.flows, page.olderFor(bars.size), known.olderFlows)
            }
            known.olderFlows?.let { until ->
                val page = flowPage(symbol, DAYS - known.flows.orEmpty().size, until)
                val flows = joinFlows(page.items, known.flows.orEmpty())
                history = History(known.day, known.finished, history.bars, flows, history.olderBars, page.olderFor(flows.size))
            }
        } catch (e: TossException) {
            return failed(symbol, history, e)
        }
        received(symbol, history, fresh)
        return null
    }

    private fun received(symbol: String, history: History, fresh: Boolean) =
        _state.update { it + (symbol to Feed(history, fresh)) }

    private fun failed(symbol: String, history: History?, error: TossException): TossException {
        if (error.isPermanent) throw error
        _state.update { it + (symbol to Feed(history, fresh = false, error)) }
        return error
    }

    /** 오래된 순서의 기록과 그보다 오래된 기록을 받을 때 쓸 값. */
    private class Page<T>(val items: List<T>, val older: String?) {
        /** 모두 [size]개가 모였을 때 더 받아야 하면 그 위치. */
        fun olderFor(size: Int) = older.takeIf { size < DAYS && items.isNotEmpty() }
    }

    /** 같은 거래일이면 최근 봉만 받아 잇고, 수정주가가 바뀌어 지난 종가가 달라졌으면 처음부터 새로 받는다. */
    private suspend fun fetchBars(symbol: String, country: Country, known: List<Bar>?): Page<Bar> {
        if (!known.isNullOrEmpty()) {
            val recent = barPage(symbol, country, RECENT_DAYS).items
            val closes = known.dropLast(1).associate { it.key to it.close }
            val rewritten = recent.any { bar -> closes[bar.key]?.let { it.compareTo(bar.close) != 0 } == true }
            if (!rewritten) return Page(mergeBars(known, recent), older = null)
        }
        val page = barPage(symbol, country, DAYS)
        return Page(page.items, page.olderFor(page.items.size))
    }

    private suspend fun fetchFlows(symbol: String, known: List<InvestorFlow>?): Page<InvestorFlow> {
        if (!known.isNullOrEmpty()) return Page(joinFlows(known, flowPage(symbol, RECENT_DAYS).items), older = null)
        val page = flowPage(symbol, DAYS)
        return Page(page.items, page.olderFor(page.items.size))
    }

    private suspend fun barPage(symbol: String, country: Country, count: Int, before: String? = null): Page<Bar> {
        val page = toss.candles(symbol, ChartInterval.DAY.code, count.coerceAtMost(TossClient.MAX_CANDLES), before)
        val bars = page.candles.map { it.toBar(ChartInterval.DAY, country) }.distinctBy { it.key }.sortedBy { it.key }
        // 다음 위치가 요청한 위치 그대로면 더 받을 것이 없다.
        return Page(bars, page.nextBefore.takeUnless { it == before })
    }

    private suspend fun flowPage(symbol: String, count: Int, until: String? = null): Page<InvestorFlow> {
        val page = toss.investorTrading(symbol, count.coerceAtMost(TossClient.MAX_INVESTOR_RECORDS), until)
        val flows = page.records.map {
            InvestorFlow(
                day = it.date.toEpochDay(),
                foreigner = it.foreigner.netBuyVolume,
                institution = it.institution.netBuyVolume,
                confirmed = it.individual != null,
                volume = totalVolume(it),
            )
        }
        return Page(flows.distinctBy { it.day }.sortedBy { it.day }, page.nextUntil.takeUnless { it == until })
    }

    /** 겹치는 날은 [newer]의 것을 쓴다. */
    private fun joinFlows(older: List<InvestorFlow>, newer: List<InvestorFlow>): List<InvestorFlow> {
        val first = newer.firstOrNull()?.day ?: return older
        return older.filter { it.day < first } + newer
    }

    /** 매수 수량을 모두 더하면 그날 거래량이다. 빠진 분류가 있으면 알 수 없다. */
    private fun totalVolume(record: InvestorRecord): BigDecimal? {
        val individual = record.individual ?: return null
        val other = record.otherCorporation ?: return null
        return individual.buyVolume + record.foreigner.buyVolume + record.institution.buyVolume + other.buyVolume
    }

    private val History.state get() = DayState(day, finished)

    private companion object {
        /** 오늘과 마지막 완료일을 빼고도 240거래일이 남고, 기록이 빠진 날이 있어도 채울 여유가 있다. */
        const val DAYS = 260
        const val RECENT_DAYS = 5
        val IDLE = 1.seconds
    }
}
