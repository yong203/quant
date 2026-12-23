package io.github.yong203.quant.ui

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
}
