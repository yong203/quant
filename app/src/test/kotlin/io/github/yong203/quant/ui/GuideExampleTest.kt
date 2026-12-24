package io.github.yong203.quant.ui

import io.github.yong203.quant.monitor.DEFAULT_MEASURES
import io.github.yong203.quant.monitor.Measure
import org.junit.Assert.assertEquals
import org.junit.Test

/** 안내서의 글이 말하는 값과 예시 카드가 어긋나지 않는지 본다. */
class GuideExampleTest {
    @Test
    fun `예시 카드는 그날 화면에 보인 값과 같다`() {
        val example = GuideExample
        assertEquals(DEFAULT_MEASURES, example.gauges.columns.keys.toList())
        assertEquals(listOf(53, 31, 21), example.levels(Measure.PRICE))
        assertEquals(listOf(50, 45, 45), example.levels(Measure.VOLUME))
        assertEquals(listOf(80, 80, 80), example.levels(Measure.FOREIGNER))
        assertEquals(listOf(75, 78, 82), example.levels(Measure.INSTITUTION))
        assertEquals("+4.9%", example.value(Measure.FOREIGNER))
        assertEquals("+5.2%", example.value(Measure.INSTITUTION))
        assertEquals("+2.70%", formatRate(GuideExample.quote.changeRate!!))
        assertEquals("1,285,904", formatVolume(GuideExample.foreignerNet))
        assertEquals(listOf("합계 -1,440만", "합계 -3,507만", "합계 -5,622만"), GuideExample.sums(Measure.FOREIGNER))
    }

    /** 토스에서 받은 기록으로 앱과 따로 계산한 값. */
    @Test
    fun `글에 쓰는 새 항목의 값도 실제 값과 같다`() {
        val expected = mapOf(
            Measure.CHANGE to ("+2.70%" to listOf(70, 73, 75)),
            Measure.RANGE to ("4.11%" to listOf(35, 30, 28)),
            Measure.INDIVIDUAL to ("-9.8%" to listOf(15, 20, 18)),
            Measure.PENSION to ("-2.42%" to listOf(0, 0, 0)),
            Measure.FOREIGN_HOLDING to ("45.56%" to listOf(5, 3, 2)),
            Measure.PROGRAM to ("+7.6%" to listOf(85, 88, 92)),
            Measure.SHORT_SELLING to ("2.09%" to listOf(70, 53, 47)),
            Measure.CREDIT to ("0.30%" to listOf(90, 69, 46)),
        )
        assertEquals(expected, expected.keys.associateWith { GuideExample.value(it) to GuideExample.levels(it) })
    }
}
