package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import org.junit.Assert.assertEquals
import org.junit.Test

class CardStocksTest {
    @Test
    fun `저장한 값이 없으면 아무 종목도 고르지 않은 것이다`() {
        assertEquals(emptyList<Stock>(), CardStocks.decode(null).shown(stocks("ABC")))
    }

    @Test
    fun `고른 종목만 받은 순서대로 보이고 새 종목은 꺼져 있다`() {
        val chosen = CardStocks().toggle("C").toggle("A")
        assertEquals(stocks("AC"), chosen.shown(stocks("ABC")))
        assertEquals(stocks("CA"), chosen.shown(stocks("XCBA")))
        assertEquals(stocks("C"), chosen.toggle("A").shown(stocks("ABC")))
    }

    @Test
    fun `저장한 선택을 그대로 되살린다`() {
        for (chosen in listOf(CardStocks(), CardStocks(setOf("005930", "AAPL")))) {
            assertEquals(chosen, CardStocks.decode(chosen.encode()))
        }
    }

    @Test
    fun `보유도 관심도 아닌 종목은 선택에서 지워 다시 추가하면 꺼져 있다`() {
        val chosen = CardStocks(setOf("A", "B"))
        assertEquals(chosen, chosen.remember(stocks("ABC")))
        val left = chosen.remember(stocks("AC"))
        assertEquals(CardStocks(setOf("A")), left)
        assertEquals(stocks("A"), left.shown(stocks("ABC")))
    }

    private fun stocks(symbols: String) = symbols.map { Stock("$it", "$it", Country.KR) }
}
