package io.github.yong203.quant.ui

import io.github.yong203.quant.monitor.Gauge
import io.github.yong203.quant.monitor.Measure
import io.github.yong203.quant.monitor.Partial
import io.github.yong203.quant.toss.Country
import java.math.BigDecimal
import java.time.LocalDate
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

    @Test
    fun `제목 아래에는 값과 상태나 날짜를 함께 보이고 가격과 거래량은 날짜만 보인다`() {
        val day = LocalDate.of(2026, 12, 22)
        assertEquals("+4.9% 잠정", formatReading(Measure.FOREIGNER, Gauge(emptyList(), partial = Partial.PROVISIONAL, value = 0.049)))
        assertEquals("45.56% 12/22", formatReading(Measure.FOREIGN_HOLDING, Gauge(emptyList(), day, value = 0.4556)))
        assertEquals("–", formatReading(Measure.CREDIT, Gauge(emptyList())))
        assertEquals("12/22", formatReading(Measure.VOLUME, Gauge(emptyList(), day)))
        assertEquals("", formatReading(Measure.PRICE, Gauge(emptyList())))
    }

    @Test
    fun `합계는 부호와 만, 억으로 짧게 쓴다`() {
        val expected = mapOf(
            0L to "0", 9_876L to "+9,876", -9_999L to "-9,999", 10_000L to "+1.0만", -24_636L to "-2.5만",
            99_499L to "+9.9만", 99_500L to "+10만", 12_340_000L to "+1,234만", -99_994_999L to "-9,999만",
            99_995_000L to "+1.0억", -440_706_675L to "-4.4억", 123_456_789_000L to "+1,234.6억",
        )
        for ((value, text) in expected) assertEquals("합계 $text", formatSum(BigDecimal(value)))
        assertEquals("합계 –", formatSum(null))
    }
}
