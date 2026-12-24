package io.github.yong203.quant.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class QuoteSizeTest {
    @Test
    fun `종목이 늘면 한 화면에 들어가는 가장 큰 단계를 쓰고, 다 들어가지 않으면 가장 작은 단계다`() {
        val sizes = listOf(0, 6, 7, 15, 16, 24, 25, 60).map(QuoteSize::of)
        val expected = listOf(QuoteSize.LARGE, QuoteSize.MEDIUM, QuoteSize.SMALL).flatMap { listOf(it, it) } + QuoteSize.SMALL + QuoteSize.SMALL
        assertEquals(expected, sizes)
    }
}
