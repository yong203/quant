package io.github.yong203.quant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuoteSizeTest {
    @Test
    fun `종목이 늘면 한 화면에 들어가는 가장 큰 단계를 쓰고, 다 들어가지 않으면 가장 작은 단계다`() {
        val sizes = listOf(0, 6, 7, 15, 16, 24, 25, 60).map(QuoteSize::of)
        val expected = listOf(QuoteSize.LARGE, QuoteSize.MEDIUM, QuoteSize.SMALL).flatMap { listOf(it, it) } + QuoteSize.SMALL + QuoteSize.SMALL
        assertEquals(expected, sizes)
    }

    @Test
    fun `쓰는 줄 수로 나눠 화면을 꽉 채우고 1픽셀도 넘지 않는다`() {
        for (available in 1300..1380) for (count in 3..24) {
            val size = QuoteSize.of(count)
            val rows = (count + size.columns - 1) / size.columns
            val used = rows * height(count, available) + (rows + 1) * GAP
            assertTrue("$count 종목, $available", used in available - rows + 1..available)
        }
    }

    @Test
    fun `17종목은 다섯 줄, 21종목부터는 여섯 줄로 나눈다`() {
        assertEquals((1343 - 6 * GAP) / 5, height(17))
        assertEquals(height(17), height(20))
        assertEquals((1343 - 7 * GAP) / 6, height(21))
        assertEquals("스크롤해도 칸의 크기는 같다", height(24), height(60))
    }

    @Test
    fun `한 줄뿐이면 상한까지만 커지고, 화면이 낮으면 하한을 지킨다`() {
        assertEquals(680, height(0))
        assertEquals(680, height(2))
        assertEquals(204, height(24, available = 600))
    }

    private fun height(count: Int, available: Int = 1343) = QuoteSize.of(count).cellHeight(count, available, GAP, 204..680)

    private companion object {
        const val GAP = 9
    }
}
