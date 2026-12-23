package io.github.yong203.quant.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class GaugeZoneTest {
    @Test
    fun `바늘이 가리키는 구간을 고르고 경계는 가운데 쪽에 넣는다`() {
        val zones = mapOf(0.0 to 0, 0.049 to 0, 0.05 to 1, 0.199 to 1, 0.2 to 2, 0.5 to 2, 0.8 to 2, 0.801 to 3, 0.95 to 3, 0.951 to 4, 1.0 to 4)
        for ((position, zone) in zones) assertEquals("$position", zone, GAUGE_ZONES.indexOf(gaugeZone(position)))
    }
}
