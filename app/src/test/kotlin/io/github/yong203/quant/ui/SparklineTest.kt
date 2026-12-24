package io.github.yong203.quant.ui

import io.github.yong203.quant.monitor.Bar
import java.math.BigDecimal
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SparklineTest {
    @Test
    fun `점을 줄여도 첫 체결가, 최고가, 최저가, 현재가가 남고 시각은 늘어난다`() {
        repeat(200) { seed ->
            val random = Random(seed)
            val bars = bars(random)
            val points = linePoints(bars, 1000.5, maxCount = 40)
            assertTrue(points.size <= 45)
            assertEquals(bars.first().open.toDouble(), points.first().price, 0.0)
            assertEquals(1000.5, points.last().price, 0.0)
            val inner = points.dropLast(1).map { it.price }
            assertEquals(bars.maxOf { it.high }.toDouble(), inner.max(), 0.0)
            assertEquals(bars.minOf { it.low }.toDouble(), inner.min(), 0.0)
            assertTrue(points.zipWithNext().all { (a, b) -> a.time < b.time })
        }
    }

    @Test
    fun `비는 분은 시각만큼 벌어진다`() {
        val bars = listOf(bar(1, 100, 100, 100, 100), bar(2, 100, 101, 100, 101), bar(100, 101, 103, 101, 103))
        assertEquals(listOf(0.0, 100.0), linePoints(bars, 103.0, 10).let { listOf(it.first().time, it.last().time) })
        assertTrue(linePoints(emptyList(), 1.0, 10).isEmpty())
        assertEquals(4, linePoints(bars.take(1), 100.0, 10).size)
    }

    @Test
    fun `이은 곡선은 두 점 사이에서 두 점의 값을 넘지 않는다`() {
        repeat(200) { seed ->
            val random = Random(seed)
            val points = linePoints(bars(random), 1000.0, maxCount = 60)
            val xs = FloatArray(points.size) { points[it].time.toFloat() }
            val ys = FloatArray(points.size) { points[it].price.toFloat() }
            val slopes = monotoneSlopes(xs, ys)
            for (i in 1..xs.lastIndex) {
                val third = (xs[i] - xs[i - 1]) / 3
                val a = ys[i - 1] + slopes[i - 1] * third
                val b = ys[i] - slopes[i] * third
                val range = minOf(ys[i - 1], ys[i]) - 0.01f..maxOf(ys[i - 1], ys[i]) + 0.01f
                for (step in 0..20) {
                    val t = step / 20f
                    val u = 1 - t
                    val y = u * u * u * ys[i - 1] + 3 * u * u * t * a + 3 * u * t * t * b + t * t * t * ys[i]
                    assertTrue("$y in $range", y in range)
                }
            }
        }
    }

    @Test
    fun `전 거래일 종가가 그날의 움직임 안이나 가까이에 있으면 실제 높이에 온다`() {
        assertEquals(60f, scale(105.0, 100.0, 110.0).y(105.0), 0.01f)
        for (base in listOf(97.0, 113.0)) {
            val scale = scale(base, 100.0, 110.0)
            assertTrue(base in scale.min - 1e-9..scale.max + 1e-9)
            assertTrue(share(scale, 100.0, 110.0) >= 0.7)
        }
    }

    @Test
    fun `전 거래일 종가가 멀면 범위 밖에 두고 그날의 움직임이 높이의 70%를 쓴다`() {
        for (base in listOf(50.0, 95.0, 115.0, 300.0)) {
            val scale = scale(base, 100.0, 110.0)
            assertEquals(0.7, share(scale, 100.0, 110.0), 1e-6)
            assertTrue(base < scale.min || base > scale.max)
            // 선은 점선이 붙은 가장자리에서 30% 떨어져 있어 넘나드는 것처럼 보이지 않는다.
            val gap = if (base < 100) 100 - scale.min else scale.max - 110
            assertEquals(0.3, gap / (scale.max - scale.min), 1e-6)
        }
    }

    @Test
    fun `점선이 가장자리에 붙는 순간에 높이가 튀지 않는다`() {
        val edge = 100 - 10 * (1 / 0.7 - 1)
        val before = scale(edge + 1e-6, 100.0, 110.0)
        val after = scale(edge - 1e-6, 100.0, 110.0)
        assertEquals(before.min, after.min, 1e-4)
        assertEquals(before.max, after.max, 1e-4)
    }

    @Test
    fun `거의 움직이지 않은 날은 가격의 1%까지 넓혀 작게 보인다`() {
        assertEquals(0.2, share(scale(1000.0, 1000.0, 1002.0), 1000.0, 1002.0), 1e-6)
        // 종가가 조금 멀면 그쪽으로 넓혀 실제 높이에 둔다.
        scale(995.0, 1000.0, 1002.0).let { assertTrue(995.0 in it.min..it.max) }
        // 갭 상승 뒤 움직이지 않은 날도 부풀리지 않는다.
        assertTrue(share(scale(900.0, 1000.0, 1002.0), 1000.0, 1002.0) < 0.25)
        assertEquals(60f, scale(100.0, 100.0, 100.0).y(100.0), 0.01f)
        assertEquals(60f, scale(null, 100.0, 100.0).y(100.0), 0.01f)
    }

    private fun scale(base: Double?, vararg prices: Double) =
        lineScale(prices.mapIndexed { index, price -> LinePoint(index.toDouble(), price) }, base, top = 10f, height = 100f)

    /** 최저가와 최고가 사이가 높이에서 차지하는 비율. */
    private fun share(scale: VerticalScale, low: Double, high: Double) = (high - low) / (scale.max - scale.min)

    /** 몇 분씩 비는 하루. */
    private fun bars(random: Random): List<Bar> {
        var price = 1000
        return (1..700).filter { random.nextInt(3) > 0 }.map { minute ->
            val open = price
            price += random.nextInt(-9, 10)
            bar(minute, open, maxOf(open, price) + random.nextInt(9), minOf(open, price) - random.nextInt(9), price)
        }
    }

    private fun bar(key: Int, open: Int, high: Int, low: Int, close: Int) =
        Bar(key.toLong(), BigDecimal(open), BigDecimal(high), BigDecimal(low), BigDecimal(close), null)
}
