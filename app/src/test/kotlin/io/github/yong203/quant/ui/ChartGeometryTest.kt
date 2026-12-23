package io.github.yong203.quant.ui

import io.github.yong203.quant.monitor.Bar
import io.github.yong203.quant.monitor.ChartInterval
import io.github.yong203.quant.toss.Country
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartGeometryTest {
    private val width = 100f
    private val slots = 2f..40f

    private fun bars(keys: LongRange, price: Int = 100) = keys.map { key ->
        price.toBigDecimal().let { Bar(key, it, it, it, it, null) }
    }

    @Test
    fun `최신 봉을 오른쪽 끝에 맞추고 보이는 봉만 고른다`() {
        val bars = bars(1L..100L)
        val view = Viewport(10f)
        assertEquals(90..99, view.visible(bars, width))
        assertEquals(95f, view.x(99, bars, width))
        assertEquals(5f, view.x(90, bars, width))
        assertEquals(97..99, view.visible(bars.takeLast(3), width).let { it.first + 97..it.last + 97 })
        assertTrue(view.visible(emptyList(), width).isEmpty())
    }

    @Test
    fun `이동하면 걸친 봉까지 보이고 양 끝을 넘지 않는다`() {
        val bars = bars(1L..100L)
        val moved = Viewport(10f).pan(25f, bars, width)
        assertEquals(87..97, moved.visible(bars, width))
        assertEquals(120f, moved.x(99, bars, width))
        assertEquals(0..9, Viewport(10f).pan(1e6f, bars, width).visible(bars, width))
        assertEquals(Viewport(10f), moved.pan(-1e6f, bars, width))
        assertEquals(Viewport(10f), Viewport(10f).pan(50f, bars.take(5), width))
    }

    @Test
    fun `과거 봉이 붙거나 새 봉이 생겨도 보던 자리가 움직이지 않는다`() {
        val bars = bars(101L..200L)
        val view = Viewport(10f).pan(255f, bars, width)
        val x = view.x(70, bars, width)
        assertEquals(x, view.x(170, bars(1L..200L), width))
        assertEquals(x, view.x(70, bars(101L..203L), width))
        // 끝을 보고 있으면 새 봉을 따라간다.
        assertEquals(95f, Viewport(10f).x(102, bars(101L..203L), width))
    }

    @Test
    fun `확대해도 손가락 아래의 봉이 제자리에 있다`() {
        val bars = bars(1L..500L)
        val view = Viewport(10f).pan(1000f, bars, width)
        val index = view.indexAt(45f, bars, width)!!
        val zoomed = view.zoom(2f, view.x(index, bars, width), bars, width, slots)
        assertEquals(20f, zoomed.slot)
        assertEquals(view.x(index, bars, width), zoomed.x(index, bars, width), 0.01f)
        assertEquals(40f, view.zoom(100f, 0f, bars, width, slots).slot)
        assertEquals(2f, view.zoom(0.001f, 0f, bars, width, slots).slot)
    }

    @Test
    fun `누른 자리의 봉을 찾는다`() {
        val bars = bars(1L..100L)
        assertEquals(99, Viewport(10f).indexAt(99f, bars, width))
        assertEquals(90, Viewport(10f).indexAt(0f, bars, width))
        assertEquals(0, Viewport(10f).indexAt(0f, bars.take(3), width))
        assertNull(Viewport(10f).indexAt(0f, emptyList(), width))
    }

    @Test
    fun `가격이 높을수록 위에 그리고 가격이 하나여도 나눌 수 있다`() {
        val scale = VerticalScale.ofPrices(bars(1L..1L, 100) + bars(2L..2L, 200), 0f, 110f)
        assertEquals(5f, scale.y(200.0), 0.01f)
        assertEquals(105f, scale.y(100.0), 0.01f)
        assertEquals(55f, VerticalScale.ofPrices(bars(1L..1L), 0f, 110f).y(100.0), 0.01f)
    }

    @Test
    fun `눈금을 읽기 쉬운 값으로 끊는다`() {
        assertEquals(listOf("72000", "72500", "73000"), ticks(71800.0, 73100.0, 4, "1"))
        assertEquals(listOf("0.12", "0.14", "0.16"), ticks(0.11, 0.17, 4, "0.0001"))
        assertEquals(listOf("100", "101"), ticks(99.5, 101.5, 20, "1"))
        assertEquals(emptyList<String>(), ticks(1.0, 1.0, 4, "1"))
    }

    @Test
    fun `가격 범위가 어떻든 눈금이 4개에서 8개 나온다`() {
        assertEquals(listOf("120", "140", "160", "180", "200", "220", "240"), ticks(110.6, 251.4, 8, "0.0001"))
        for (low in listOf(0.5, 117.0, 1_234.0, 72_000.0, 1_500_000.0)) {
            for (percent in 2..150) {
                val high = low * (1 + percent / 100.0)
                val count = ticks(low, high, 8, "0.0001").size
                assertTrue("$low~$high: $count", count in 4..8)
            }
        }
    }

    @Test
    fun `일봉 축은 촘촘하지 않은 단위로 끊고 해가 바뀌면 해를 적는다`() {
        val start = LocalDate.parse("2025-11-15").toEpochDay()
        val labels = labels(bars(start..start + 80), 5f, 100f, ChartInterval.DAY, Country.KR)
        assertEquals(listOf("2025.12.1", "2026.1.1", "2/1"), labels)
    }

    @Test
    fun `분봉 축은 현지 시각으로 적고 날이 바뀌면 날짜를 적는다`() {
        val start = Instant.parse("2026-03-25T03:30:00Z").epochSecond / 60
        val bars = bars(start..start + 90)
        assertEquals(listOf("3/25 00:00", "00:30", "01:00"), labels(bars, 5f, 100f, ChartInterval.MINUTE, Country.US))
        assertEquals(listOf("3/25 13:00", "13:30", "14:00"), labels(bars, 5f, 100f, ChartInterval.MINUTE, Country.KR))
    }

    private fun ticks(min: Double, max: Double, count: Int, step: String) =
        priceTicks(min, max, count, BigDecimal(step)).map { it.stripTrailingZeros().toPlainString() }

    private fun labels(bars: List<Bar>, slot: Float, gap: Float, interval: ChartInterval, country: Country) =
        timeLabels(bars, bars.indices, slot, gap, interval, country).map { it.text }
}
