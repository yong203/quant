package io.github.yong203.quant.ui

import io.github.yong203.quant.monitor.Measure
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
        assertEquals("+3.2%", formatValue(Measure.FOREIGNER, 0.0324))
        assertEquals("-12.5%", formatValue(Measure.PROGRAM, -0.125))
        assertEquals("0.0%", formatValue(Measure.INDIVIDUAL, -0.0004))
        assertEquals("-0.04%", formatValue(Measure.PENSION, -0.0004))
        assertEquals("0.00%", formatValue(Measure.CHANGE, -0.00004))
        assertEquals("0.42%", formatValue(Measure.CREDIT, 0.0042))
        assertEquals("50.89%", formatValue(Measure.FOREIGN_HOLDING, 0.5089))
        assertEquals("43%", formatShare(BigDecimal("0.4321")))
    }
}
