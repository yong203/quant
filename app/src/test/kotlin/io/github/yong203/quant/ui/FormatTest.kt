package io.github.yong203.quant.ui

import io.github.yong203.quant.monitor.Score
import io.github.yong203.quant.toss.Country
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test
    fun `금액과 비율에 부호와 단위를 붙인다`() {
        assertEquals("72,000원", formatPrice(BigDecimal("72000"), Country.KR))
        assertEquals("$0.1234", formatPrice(BigDecimal("0.1234"), Country.US))
        assertEquals("-$1,234.50", signed(BigDecimal("-1234.5"), ::formatUsd))
        assertEquals("+550,000원", signed(BigDecimal("550000"), ::formatKrw))
        assertEquals("+9.83%", formatRate(BigDecimal("0.0983")))
        assertEquals("-1.00%", formatRate(BigDecimal("-0.01")))
        assertEquals("0.00%", formatRate(BigDecimal("0")))
    }

    @Test
    fun `지표에 부호를 붙이고 반올림해 0이면 붙이지 않는다`() {
        assertEquals("+1.3", formatZ(1.26))
        assertEquals("-14.1", formatZ(-14.1))
        assertEquals("0.0", formatZ(-0.04))
        assertEquals("+3.2%", formatNetShare(0.0324))
        assertEquals("-12.5%", formatNetShare(-0.125))
        assertEquals("0.0%", formatNetShare(-0.0004))
        assertEquals("상위 5%", formatRank(Score(position = 1.0, high = true, tail = 1 / 21.0, z = null)))
        assertEquals("상위 1%", formatRank(Score(position = 1.0, high = true, tail = 1 / 121.0, z = null)))
        assertEquals("상위 1% 미만", formatRank(Score(position = 1.0, high = true, tail = 1 / 241.0, z = null)))
        assertEquals("하위 1% 미만", formatRank(Score(position = 0.0, high = false, tail = 1 / 241.0, z = null)))
        assertEquals("하위 50%", formatRank(Score(position = 0.49, high = false, tail = 0.5, z = null)))
        assertEquals("43%", formatShare(BigDecimal("0.4321")))
    }
}
