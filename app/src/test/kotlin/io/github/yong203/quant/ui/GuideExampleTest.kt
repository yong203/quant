package io.github.yong203.quant.ui

import io.github.yong203.quant.monitor.Gauge
import org.junit.Assert.assertEquals
import org.junit.Test

/** 안내서의 글이 말하는 값과 예시 카드가 어긋나지 않는지 본다. */
class GuideExampleTest {
    @Test
    fun `예시 카드는 그날 화면에 보인 값과 같다`() {
        val gauges = GuideExample.gauges
        assertEquals(listOf("상위 48%", "하위 32%", "하위 21%"), gauges.price.ranks())
        assertEquals(listOf("상위 50%", "하위 46%", "하위 46%"), gauges.volume.ranks())
        assertEquals(listOf("상위 24%", "상위 22%", "상위 21%"), gauges.foreigner!!.ranks())
        assertEquals(listOf("상위 29%", "상위 24%", "상위 20%"), gauges.institution!!.ranks())
        assertEquals("+4.9%", formatNetShare(gauges.foreigner!!.netShare!!))
        assertEquals("+5.2%", formatNetShare(gauges.institution!!.netShare!!))
        assertEquals("+2.70%", formatRate(GuideExample.quote.changeRate!!))
        assertEquals("1,285,904", formatVolume(GuideExample.foreignerNet))
    }

    private fun Gauge.ranks() = scores.map { formatRank(it!!) }
}
