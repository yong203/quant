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
                for ((symbol, country) in stocks.value) {
                    val day = today(country) ?: continue
                    if (!isDue(next[symbol], _state.value[symbol]?.value, day)) continue
                    val error = refresh(symbol, country, day)
                    val failures = if (error == null) 0 else (next[symbol]?.failures ?: 0) + 1
                    val pause = when {
                        error != null -> backoff(failures - 1)
                        day.finished -> closedRefresh
                        else -> openRefresh
                    }
                    next[symbol] = Next(TimeSource.Monotonic.markNow() + pause, failures)
                    delay(spacing)
                }
                delay(IDLE)
            }
        } finally {
            _state.update { all -> all.mapValues { it.value.copy(fresh = false) } }
        }
    }

    /** 장이 끝나거나 거래일이 바뀌면 간격을 기다리지 않는다. */
    private fun isDue(next: Next?, known: History?, day: DayState): Boolean =
        next == null || next.at.hasPassedNow() || next.failures == 0 && known != null && known.state != day

    /** 한 종목의 실패는 돌려주기만 하고 다른 종목은 계속 받는다. 다시 해도 안 되는 오류는 던진다. */
    private suspend fun refresh(symbol: String, country: Country, day: DayState): TossException? {
        val old = _state.value[symbol]?.value
        val known = old?.takeIf { it.day == day.date }
        val bars = try {
            fetchBars(symbol, country, known?.bars)
        } catch (e: TossException) {
            return failed(symbol, old, e)
        }
        val flows = if (country == Country.KR) {
            try {
                fetchFlows(symbol, known?.flows)
            } catch (e: TossException) {
                // 가격과 거래량은 받은 값으로 보인다.
                return failed(symbol, History(day.date, day.finished, bars, known?.flows.orEmpty()), e)
            }
        } else {
            null
        }
        val history = History(day.date, day.finished, bars, flows)
        _state.update { it + (symbol to Feed(history, fresh = true)) }
        return null
    }

    private fun failed(symbol: String, history: History?, error: TossException): TossException {
        if (error.isPermanent) throw error
        _state.update { it + (symbol to Feed(history, fresh = false, error)) }
        return error
    }

    /** 같은 거래일이면 최근 봉만 받아 잇고, 수정주가가 바뀌어 지난 종가가 달라졌으면 모두 새로 받는다. */
    private suspend fun fetchBars(symbol: String, country: Country, known: List<Bar>?): List<Bar> {
        suspend fun fetch(count: Int) = toss.candles(symbol, ChartInterval.DAY.code, count).candles
            .map { it.toBar(ChartInterval.DAY, country) }.distinctBy { it.key }.sortedBy { it.key }
        if (known.isNullOrEmpty()) return fetch(DAYS)
        val recent = fetch(RECENT_DAYS)
        val closes = known.dropLast(1).associate { it.key to it.close }
        val rewritten = recent.any { bar -> closes[bar.key]?.let { it.compareTo(bar.close) != 0 } == true }
        return if (rewritten) fetch(DAYS) else mergeBars(known, recent)
    }

    private suspend fun fetchFlows(symbol: String, known: List<InvestorFlow>?): List<InvestorFlow> {
        val count = if (known.isNullOrEmpty()) DAYS else RECENT_DAYS
        val fetched = toss.investorTrading(symbol, count).map {
            InvestorFlow(
                day = it.date.toEpochDay(),
                foreigner = it.foreigner.netBuyVolume,
                institution = it.institution.netBuyVolume,
                confirmed = it.individual != null,
                volume = totalVolume(it),
            )
        }.distinctBy { it.day }.sortedBy { it.day }
        val first = fetched.firstOrNull()?.day ?: return known.orEmpty()
        return known.orEmpty().filter { it.day < first } + fetched
    }

    /** 매수 수량을 모두 더하면 그날 거래량이다. 빠진 분류가 있으면 알 수 없다. */
    private fun totalVolume(record: InvestorRecord): BigDecimal? {
        val individual = record.individual ?: return null
        val other = record.otherCorporation ?: return null
        return individual.buyVolume + record.foreigner.buyVolume + record.institution.buyVolume + other.buyVolume
    }

    private val History.state get() = DayState(day, finished)

    private companion object {
        /** 오늘과 마지막 완료일을 빼고도 60거래일이 남고, 기록이 빠진 날이 있어도 채울 여유가 있다. */
        const val DAYS = 100
        const val RECENT_DAYS = 5
        val IDLE = 1.seconds
    }
}
