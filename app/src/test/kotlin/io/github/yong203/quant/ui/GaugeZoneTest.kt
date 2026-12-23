package io.github.yong203.quant.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class GaugeZoneTest {
    @Test
    fun `바늘이 가리키는 구간을 고르고 경계는 가운데 쪽에 넣는다`() {
        val zones = mapOf(0 to 0, 4 to 0, 5 to 1, 19 to 1, 20 to 2, 50 to 2, 80 to 2, 81 to 3, 95 to 3, 96 to 4, 100 to 4)
        for ((level, zone) in zones) assertEquals("$level", zone, GAUGE_ZONES.indexOf(gaugeZone(level)))
    }
}
