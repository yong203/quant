package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.ListedStock
import io.github.yong203.quant.toss.TossException
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StockCatalogTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val fetched = mutableListOf<String>()
    private var today = LocalDate.parse("2026-03-25")
    private var failing = false
    private var failingMarket: String? = null
    private var listings = mapOf("KOSPI" to listOf(ListedStock("005930", "삼성전자")))

    private fun catalog() = StockCatalog(
        folder.root,
        fetch = { market ->
            if (failing) throw TossException.Network(IOException())
            fetched += market
            if (market == failingMarket) throw TossException.Network(IOException())
            listings[market].orEmpty()
        },
        today = { today },
    )

    @Test
    fun `시장마다 하루 한 번만 받고 앱을 다시 켜도 저장한 목록을 쓴다`() = runBlocking {
        val first = catalog()
        first.refresh()
        first.refresh()
        val second = catalog()
        second.refresh()
        assertEquals(7, fetched.size)
        assertEquals(listOf(Stock("005930", "삼성전자", Country.KR)), second.stocks.value)
        today = today.plusDays(1)
        second.refresh()
        assertEquals(14, fetched.size)
    }

    @Test
    fun `받지 못하면 지난 목록을 쓴다`() = runBlocking {
        catalog().refresh()
        today = today.plusDays(1)
        failing = true
        val later = catalog()
        assertTrue(runCatching { later.refresh() }.exceptionOrNull() is TossException.Network)
        assertEquals(1, later.stocks.value.size)
    }

    @Test
    fun `시장을 옮긴 종목이 두 목록에 있으면 새로 받은 쪽만 남긴다`() = runBlocking {
        listings = mapOf("KOSDAQ" to listOf(ListedStock("035720", "옛 이름")))
        catalog().refresh()
        today = today.plusDays(1)
        listings = mapOf("KOSPI" to listOf(ListedStock("035720", "새 이름")))
        failingMarket = "KOSDAQ"
        val moved = catalog()
        assertTrue(runCatching { moved.refresh() }.isFailure)
        assertEquals(listOf("새 이름"), moved.stocks.value.map { it.name })

        // 반대로 옮겨도 시장 순서가 아니라 받은 날짜로 고른다.
        today = today.plusDays(1)
        listings = mapOf("KOSDAQ" to listOf(ListedStock("035720", "더 새 이름")))
        failingMarket = null
        val stale = File(folder.root, "KOSPI.json").readText()
        catalog().refresh()
        File(folder.root, "KOSPI.json").writeText(stale)
        failingMarket = "KOSPI"
        val back = catalog()
        assertTrue(runCatching { back.refresh() }.isFailure)
        assertEquals(listOf("더 새 이름"), back.stocks.value.map { it.name })
    }

    @Test
    fun `저장한 파일이 깨지면 다시 받는다`() = runBlocking {
        catalog().refresh()
        File(folder.root, "KOSPI.json").writeText("{")
        val again = catalog()
        again.refresh()
        assertEquals(1, again.stocks.value.size)
        assertEquals(8, fetched.size)
    }

    @Test
    fun `코드와 이름으로 찾고 가까운 것을 먼저 보인다`() {
        fun stock(symbol: String, name: String) = Stock(symbol, name, Country.KR)
        val stocks = listOf(stock("1", "KODEX 삼성그룹"), stock("2", "삼성전자우"), stock("3", "삼성전자"), stock("AAPL", "애플"))
        assertEquals(listOf("3", "2"), searchStocks(stocks, "삼성 전자").map { it.symbol })
        assertEquals(listOf("2", "3", "1"), searchStocks(stocks, "삼성").map { it.symbol })
        assertEquals(listOf("AAPL"), searchStocks(stocks, "aap").map { it.symbol })
        assertEquals(emptyList<Stock>(), searchStocks(stocks, " "))
    }

    @Test
    fun `목록 끝을 넘어 옮기지 않는다`() {
        val stocks = listOf("A", "B", "C").map { Stock(it, it, Country.US) }
        assertEquals("BAC", stocks.moved("A", 1).joinToString("") { it.symbol })
        assertEquals("ACB", stocks.moved("C", -1).joinToString("") { it.symbol })
        assertEquals(stocks, stocks.moved("A", -1))
        assertEquals(stocks, stocks.moved("C", 1))
    }
}
