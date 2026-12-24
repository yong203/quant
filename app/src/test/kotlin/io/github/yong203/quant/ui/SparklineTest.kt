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
    fun `점선은 전 거래일 종가의 실제 높이라 위, 아래, 가운데에 올 수 있다`() {
        val points = listOf(LinePoint(0.0, 100.0), LinePoint(1.0, 110.0))
        fun y(base: Double) = lineScale(points, base, top = 10f, height = 100f).y(base)
        assertEquals(10f, y(120.0), 0.01f)
        assertEquals(110f, y(90.0), 0.01f)
        assertEquals(60f, y(105.0), 0.01f)
        val flat = lineScale(listOf(LinePoint(0.0, 100.0), LinePoint(1.0, 100.0)), 100.0, 10f, 100f)
        assertEquals(60f, flat.y(100.0), 0.01f)
    }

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
