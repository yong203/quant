package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.Holdings
import io.github.yong203.quant.toss.TossException
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

class DetailStockTest {
    private val loading = Feed<Holdings>()
    private val failed = loading.failed(TossException.Network(IOException()))
    private val noAccount = Feed<Holdings>(fresh = true)

    @Test
    fun `보던 종목이 목록에 있으면 그대로 보인다`() {
        for (holdings in listOf(loading, failed, noAccount)) assertEquals("B", show("ABC", last = "B", holdings = holdings))
    }

    @Test
    fun `보던 종목이나 저장한 종목이 빠지면 첫 종목을 보이고 저장한다`() {
        assertEquals("A 저장", show("AC", last = "B"))
        assertEquals("A 저장", show("AC", last = null))
    }

    @Test
    fun `보유 조회가 끝나기 전에는 기다리고 저장하지 않는다`() {
        assertEquals("없음", show("AC", last = "B", holdings = loading))
        assertEquals("B", show("BAC", last = "B"))
    }

    @Test
    fun `보유 조회에 실패하면 저장하지 않고 첫 종목을 보이다가 조회되면 원래 종목을 보인다`() {
        assertEquals("A", show("AC", last = "B", holdings = failed))
        assertEquals("B", show("BAC", last = "B", shown = "A"))
        assertEquals("A 저장", show("CA", last = "B", shown = "A"))
    }

    @Test
    fun `대신 보이던 종목은 순서가 바뀌거나 다시 조회하는 동안에도 그대로이고, 빠지면 첫 종목을 보인다`() {
        assertEquals("A", show("CA", last = "B", shown = "A", holdings = failed))
        assertEquals("A", show("CA", last = "B", shown = "A", holdings = loading))
        assertEquals("C", show("CD", last = "B", shown = "A", holdings = failed))
        // 저장한 뒤에는 마지막에 본 종목이므로 순서와 상관없다.
        assertEquals("A", show("CA", last = "A"))
    }

    @Test
    fun `종목이 없으면 저장한 종목을 지우지 않는다`() {
        for (holdings in listOf(loading, failed, noAccount)) assertEquals("없음", show("", last = "B", holdings = holdings))
    }

    private fun show(symbols: String, last: String?, shown: String? = null, holdings: Feed<Holdings> = noAccount): String {
        val stocks = symbols.map { Stock("$it", "$it", Country.KR) }
        val detail = detailStock(stocks, last, shown, holdings)
        return (detail.stock?.symbol ?: "없음") + if (detail.save) " 저장" else ""
    }
}
