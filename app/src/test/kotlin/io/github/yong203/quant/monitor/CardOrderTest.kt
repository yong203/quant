package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Amounts
import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.Holdings
import java.math.BigDecimal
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

    @Test
    fun `관심 종목만 옮기면 사이에 낀 보유 종목은 자리를 지킨다`() {
        // H와 I는 관심이 아닌 보유 종목이다.
        val order = CardOrder().remember(stocks("AHIBC"))
        val first = order.move("ABC", 'C', 0)
        assertEquals("CAB", first.shows("ABC"))
        assertEquals("CHIAB", first.shows("HIABC"))
        assertEquals("BHICA", order.move("ABC", 'A', 2).shows("HIABC"))
        assertEquals(order, order.move("ABC", 'A', -1))
    }

    @Test
    fun `보유도 관심도 아닌 종목의 자리는 지워 다시 추가하면 맨 뒤에 놓는다`() {
        val order = CardOrder().move("ABC", 'C', 0) // CAB
        val removed = order.remember(stocks("AB"))
        assertEquals(listOf("A", "B"), removed.symbols)
        assertEquals("ABC", removed.remember(stocks("ABC")).shows("CAB"))
    }

    @Test
    fun `보유 종목과 관심 종목의 목록이 같은 순서를 따른다`() {
        val order = CardOrder().move("HIAB", 'A', 0).move("AHIB", 'I', 1) // AIHB
        assertEquals("AIHB", order.shows("HIAB"))
        assertEquals("IH", order.arrange(listOf("H", "I")) { it }.joinToString(""))
        assertEquals("AB", order.shows("BA"))
    }

    @Test
    fun `보유 종목 다음에 보유하지 않은 관심 종목을 놓는다`() {
        assertEquals(stocks("BA"), allStocks(null, stocks("BA")))
        assertEquals(stocks("HBA"), allStocks(holdings("HB"), stocks("BA")))
    }

    @Test
    fun `카드에 보이는 종목만 옮겨도 숨긴 종목은 자리를 지키고, 다시 켜면 그 자리로 온다`() {
        val all = stocks("ABCDE")
        val chosen = CardStocks(setOf("A", "C", "E"))
        val moved = CardOrder().remember(all).move("ACE", 'E', 0)
        assertEquals("EBADC", moved.shows("ABCDE"))
        // 기억할 때는 숨긴 종목까지 넘기므로 자리가 지워지지 않는다.
        val order = moved.remember(all)
        assertEquals(moved, order)
        assertEquals(stocks("EAC"), chosen.shown(order.arrange(all)))
        assertEquals(stocks("EBAC"), chosen.toggle("B").shown(order.arrange(all)))
    }

    private fun holdings(symbols: String): Holdings {
        val zero = BigDecimal.ZERO
        val amounts = Amounts(krw = zero, usd = null)
        val items = symbols.map {
            Holdings.Item("$it", "$it", "KR", "KRW", zero, zero, zero, Holdings.ItemProfitLoss(zero, zero))
        }
        return Holdings(Holdings.MarketValue(amounts), Holdings.ProfitLoss(amounts, zero), Holdings.DailyProfitLoss(amounts, zero), items)
    }

    private fun stocks(symbols: String) = symbols.map { Stock("$it", "$it", Country.KR) }
    private fun CardOrder.shows(symbols: String) = arrange(stocks(symbols)).joinToString("") { it.symbol }
    private fun CardOrder.move(shown: String, symbol: Char, to: Int) = move(shown.map { "$it" }, "$symbol", to)
}
