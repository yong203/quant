package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import org.junit.Assert.assertEquals
import org.junit.Test

class CardOrderTest {
    @Test
    fun `바꾼 적이 없으면 받은 순서를 따른다`() {
        assertEquals("ABC", CardOrder.decode(null).shows("ABC"))
        assertEquals("CAB", CardOrder().remember(stocks("ABC")).shows("CAB"))
    }

    @Test
    fun `저장한 순서를 그대로 되살린다`() {
        val order = CardOrder().move("ABC", 'C', 0)
        assertEquals(order, CardOrder.decode(order.encode()))
        assertEquals("CAB", CardOrder.decode(order.encode()).shows("ABC"))
    }

    @Test
    fun `처음과 끝과 가운데로 옮긴다`() {
        assertEquals("DABC", CardOrder().move("ABCD", 'D', 0).shows("ABCD"))
        assertEquals("BCDA", CardOrder().move("ABCD", 'A', 3).shows("ABCD"))
        assertEquals("BCAD", CardOrder().move("ABCD", 'A', 2).shows("ABCD"))
        assertEquals(CardOrder(), CardOrder().move("ABCD", 'A', 4))
    }

    @Test
    fun `처음 보는 종목은 맨 뒤에 놓고 그 자리를 기억한다`() {
        val order = CardOrder().move("ABC", 'C', 0)
        assertEquals("CABXY", order.shows("XAYBC"))
        assertEquals("CABXY", order.remember(stocks("XABC")).shows("YXABC"))
    }

    @Test
    fun `잠시 없는 종목은 다시 오면 있던 자리로 돌아온다`() {
        val order = CardOrder().move("ABCD", 'D', 0) // DABC
        assertEquals("DBC", order.shows("BCD"))
        // A가 없는 동안 옮겨도 A는 두 번째 자리를 지킨다.
        assertEquals("BADC", order.move("DBC", 'B', 0).shows("ABCD"))
    }

    @Test
    fun `한 번도 바꾸지 않은 채 보유 종목이 오기 전에 옮겨도 보유 종목의 자리를 지킨다`() {
        val order = CardOrder().remember(stocks("HAB"))
        assertEquals("HBA", order.move("AB", 'B', 0).shows("HAB"))
    }

    private fun stocks(symbols: String) = symbols.map { Stock("$it", "$it", Country.KR) }
    private fun CardOrder.shows(symbols: String) = arrange(stocks(symbols)).joinToString("") { it.symbol }
    private fun CardOrder.move(shown: String, symbol: Char, to: Int) = move(shown.map { "$it" }, "$symbol", to)
}
