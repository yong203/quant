package io.github.yong203.quant.monitor

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** 화면에 보이는 자리까지 같으면 같은 등락률이다. */
private const val RATE_SCALE = 4

/** 등락률이 높은 것부터 놓는다. 없으면 맨 뒤이고, 같으면 [stocks]의 순서를 따른다. */
fun byRate(stocks: List<Stock>, rates: Map<String, BigDecimal?>): List<Stock> =
    stocks.sortedWith(compareByDescending(nullsFirst()) { rates[it.symbol]?.setScale(RATE_SCALE, RoundingMode.HALF_UP) })

/** 시세 화면의 순서. 등락률이 움직일 때마다 칸이 뛰지 않게 [every]마다 한 번만 다시 정한다. */
class RateOrder(private val every: Duration = 5.seconds) {
    private var order = emptyList<String>()
    private var rated = emptySet<String>()
    private var sortedAt: Duration? = null

    /**
     * [now]에 보일 순서. 화면을 만지는 동안([held])에는 자리를 바꾸지 않는다.
     * 종목이 늘거나 등락률을 새로 알게 되면 [every]를 기다리지 않는다.
     *
     * @param now 단조 시계의 시각.
     */
    fun arrange(stocks: List<Stock>, rates: Map<String, BigDecimal?>, now: Duration, held: Boolean): List<Stock> {
        val known = stocks.map { it.symbol }.filter { rates[it] != null }.toSet()
        val due = sortedAt.let { it == null || now - it >= every }
        if (!held && (due || stocks.any { it.symbol !in order } || !rated.containsAll(known))) {
            order = byRate(stocks, rates).map { it.symbol }
            rated = known
            sortedAt = now
        }
        val places = order.withIndex().associate { (index, symbol) -> symbol to index }
        return stocks.sortedBy { places[it.symbol] ?: Int.MAX_VALUE }
    }
}
