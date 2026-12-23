package io.github.yong203.quant.ui

import io.github.yong203.quant.monitor.Gauge
import org.junit.Assert.assertEquals
import org.junit.Test

/** 안내서의 글이 말하는 값과 예시 카드가 어긋나지 않는지 본다. */
class GuideExampleTest {
    @Test
    fun `예시 카드는 그날 화면에 보인 값과 같다`() {
        val gauges = GuideExample.gauges
        assertEquals(listOf(53, 31, 21), gauges.price.levels())
        assertEquals(listOf(50, 45, 45), gauges.volume.levels())
        assertEquals(listOf(80, 80, 80), gauges.foreigner!!.levels())
        assertEquals(listOf(75, 78, 82), gauges.institution!!.levels())
        assertEquals("+4.9%", formatNetShare(gauges.foreigner!!.netShare!!))
        assertEquals("+5.2%", formatNetShare(gauges.institution!!.netShare!!))
        assertEquals("+2.70%", formatRate(GuideExample.quote.changeRate!!))
        assertEquals("1,285,904", formatVolume(GuideExample.foreignerNet))
    }

    private fun Gauge.levels() = scores.map { it!!.level }
}
