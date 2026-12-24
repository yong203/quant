package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import java.math.BigDecimal
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Test

class RateOrderTest {
    private val stocks = listOf("A", "B", "C", "D").map { Stock(it, it, if (it == "B") Country.US else Country.KR) }
    private val order = RateOrder(every = 5.seconds)

    @Test
    fun `등락률이 높은 것부터 국내와 미국을 섞어 놓고, 없으면 맨 뒤, 화면에 같게 보이면 카드 순서다`() {
        assertEquals("BDCA", names(byRate(stocks, rates("A" to null, "B" to "0.03", "C" to "-0.02", "D" to "0.01"))))
        assertEquals("CABD", names(byRate(stocks, rates("A" to "0.01001", "B" to "0.01004", "C" to "0.0101"))))
        assertEquals("ABCD", names(byRate(stocks, emptyMap())))
    }

    @Test
    fun `들어올 때 바로 정렬하고 그 뒤로는 간격마다 한 번만 다시 정한다`() {
        assertEquals("DCBA", arrange(0, "A" to "0.01", "B" to "0.02", "C" to "0.03", "D" to "0.04"))
        val moved = arrayOf("A" to "0.05", "B" to "0.02", "C" to "0.03", "D" to "0.04")
        assertEquals("DCBA", arrange(4, *moved))
        assertEquals("ADCB", arrange(5, *moved))
        assertEquals("ADCB", arrange(9, "A" to "0", "B" to "0.02", "C" to "0.03", "D" to "0.04"))
    }

    @Test
    fun `만지는 동안에는 바꾸지 않다가 놓으면 바꾼다`() {
        arrange(0, "A" to "0.01", "B" to "0.02", "C" to "0.03", "D" to "0.04")
        val moved = arrayOf("A" to "0.05", "B" to "0.02", "C" to "0.03", "D" to "0.04")
        assertEquals("DCBA", arrange(20, *moved, held = true))
        assertEquals("ADCB", arrange(21, *moved))
    }

    @Test
    fun `등락률을 새로 알거나 종목이 늘면 바로 정하고, 만지는 동안 늘어난 종목은 맨 뒤에 둔다`() {
        assertEquals("ABCD", arrange(0))
        assertEquals("CABD", arrange(1, "C" to "0.01"))
        val rates = rates("A" to "0.01", "B" to "0.02", "C" to "0.03", "D" to "0.04")
        val fewer = stocks.filter { it.symbol != "D" }
        val fresh = RateOrder()
        assertEquals("CBA", names(fresh.arrange(fewer, rates, 0.seconds, held = false)))
        assertEquals("CBAD", names(fresh.arrange(stocks, rates, 1.seconds, held = true)))
        assertEquals("DCBA", names(fresh.arrange(stocks, rates, 2.seconds, held = false)))
        assertEquals("DCA", names(fresh.arrange(stocks.filter { it.symbol != "B" }, rates, 3.seconds, held = true)))
    }

    private fun arrange(seconds: Int, vararg rates: Pair<String, String?>, held: Boolean = false) =
        names(order.arrange(stocks, rates(*rates), seconds.seconds, held))

    private fun rates(vararg rates: Pair<String, String?>) = rates.associate { (symbol, rate) -> symbol to rate?.let(::BigDecimal) }

    private fun names(stocks: List<Stock>) = stocks.joinToString("") { it.symbol }
}
