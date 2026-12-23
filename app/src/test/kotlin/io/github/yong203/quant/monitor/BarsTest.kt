package io.github.yong203.quant.monitor

import java.math.BigDecimal
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BarsTest {
    private fun bar(key: Long, price: Int = 100, volume: Int? = 1) = price.toBigDecimal().let {
        Bar(key, it, it, it, it, volume?.toBigDecimal())
    }

    private fun bars(vararg keys: Long, price: Int = 100) = keys.map { bar(it, price) }

    @Test
    fun `받은 구간은 바꾸고 그 앞뒤는 남긴다`() {
        val merged = mergeBars(bars(1, 2, 3, 4) + bar(5, 100, volume = null), bars(3, 4, price = 200))
        assertEquals(listOf(1L, 2, 3, 4, 5), merged.map { it.key })
        assertEquals(listOf(100, 100, 200, 200, 100), merged.map { it.close.toInt() })
    }

    @Test
    fun `서버에 없는 봉이 받은 구간 안에 있으면 뺀다`() {
        assertEquals(listOf(1L, 2, 4), mergeBars(bars(1, 2, 3), bars(2, 4)).map { it.key })
        assertEquals(bars(1, 2), mergeBars(bars(1, 2), emptyList()))
        assertEquals(bars(1, 2), mergeBars(emptyList(), bars(1, 2)))
    }

    @Test
    fun `과거 봉은 겹치는 것을 빼고 붙인다`() {
        assertEquals(listOf(1L, 2, 3, 4), prependBars(bars(1, 2, 3), bars(3, 4)).map { it.key })
        assertEquals(listOf(1L, 2, 3), prependBars(bars(1, 2), bars(3)).map { it.key })
        assertEquals(listOf(3L), prependBars(bars(3, 4), bars(3)).map { it.key })
    }

    @Test
    fun `체결은 마지막 봉의 고가와 저가와 종가만 움직인다`() {
        var bars = listOf(bar(1), bar(2, volume = 7))
        bars = applyTrade(bars, 2, BigDecimal("120"))
        bars = applyTrade(bars, 2, BigDecimal("90"))
        bars = applyTrade(bars, 2, BigDecimal("95"))
        val last = bars.last()
        assertEquals(listOf(100, 120, 90, 95, 7), listOf(last.open, last.high, last.low, last.close, last.volume!!).map { it.toInt() })
        assertEquals(2, bars.size)
    }

    @Test
    fun `새 구간의 체결은 봉을 만들고 지난 구간의 체결은 무시한다`() {
        val made = applyTrade(bars(1), 3, BigDecimal("120"))
        assertEquals(listOf(1L, 3), made.map { it.key })
        assertNull(made.last().volume)
        assertEquals(made, applyTrade(made, 1, BigDecimal("1")))
    }

    @Test
    fun `정각의 체결은 다음 분봉에 속한다`() {
        val end = Instant.parse("2026-03-25T00:31:00Z").epochSecond / 60
        assertEquals(end, minuteKey(Instant.parse("2026-03-25T00:30:00Z")))
        assertEquals(end, minuteKey(Instant.parse("2026-03-25T00:30:59.999Z")))
        assertEquals(end + 1, minuteKey(Instant.parse("2026-03-25T00:31:00Z")))
    }
}
