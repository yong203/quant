package io.github.yong203.quant.monitor

import io.github.yong203.quant.FakeToss
import io.github.yong203.quant.candle
import io.github.yong203.quant.candlePage
import io.github.yong203.quant.eventually
import io.github.yong203.quant.json
import io.github.yong203.quant.monitor.MarketCalendarTest.Companion.krDay
import io.github.yong203.quant.monitor.MarketCalendarTest.Companion.page
import io.github.yong203.quant.monitor.MarketCalendarTest.Companion.usDay
import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.TossException
import io.github.yong203.quant.toss.TradeStream
import java.math.BigDecimal
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MonitorTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = FakeToss()
    private val watched = MutableStateFlow(listOf(Stock("005930", "삼성전자", Country.KR)))
    private val cards = watched.value
    private lateinit var monitor: Monitor

    @Volatile private var now = Instant.parse("2026-03-25T01:00:00Z")
    @Volatile private var krPrice: Pair<String, String?> = "72000" to "2026-03-25T09:30:00+09:00"

    @Before
    fun setUp() {
        server.replies["/api/v1/market-calendar/KR"] = {
            json(result(page(krDay("2026-03-24"), krDay("2026-03-25"), krDay("2026-03-26"))))
        }
        server.replies["/api/v1/market-calendar/US"] = {
            json(result(page(usDay("2026-03-24", "2026-03-25"), usDay("2026-03-25", "2026-03-26"), usDay("2026-03-26", "2026-03-27"))))
        }
        server.replies["/api/v1/accounts"] = { json(result("""[{"accountSeq":7}]""")) }
        server.replies["/api/v1/holdings"] = {
            if (it.headers["X-Tossinvest-Account"] == "7") json(result(HOLDINGS)) else json("{}", 400)
        }
        server.replies["/api/v1/prices"] = { request ->
            val symbols = request.url.queryParameter("symbols")!!.split(",")
            if ("GONE" in symbols) {
                json("""{"error":{"code":"stock-not-found"}}""", 404)
            } else {
                json(result(symbols.joinToString(",", "[", "]") {
                    val (price, time) = if (it == "AAPL") "178.5" to "2026-03-25T22:30:00+09:00" else krPrice
                    """{"symbol":"$it","timestamp":${time?.let { t -> "\"$t\"" }},"lastPrice":"$price","currency":"KRW"}"""
                }))
            }
        }
        server.replies["/api/v1/candles"] = { request ->
            val close = if (request.url.queryParameter("symbol") == "AAPL") "170" else "71600"
            json(result(candles("99999", close)))
        }
        for (index in listOf("KOSPI", "KOSDAQ")) {
            server.replies["/api/v1/market-indicators/$index/candles"] = { json(result(candles("99999", "2000", "09:00"))) }
        }
        server.replies["/api/v1/market-indicators/prices"] = {
            json(result("""[{"symbol":"KOSPI","timestamp":"2026-03-25T09:30:00+09:00","lastPrice":"2020"},
                {"symbol":"KOSDAQ","timestamp":"2026-03-25T09:30:00+09:00","lastPrice":"1980"}]"""))
        }
        server.replies["/api/v1/exchange-rate"] = { json(result("""{"rate":"1380.5","midRate":"1375"}""")) }
        server.replies["/api/v1/stocks/all"] = { json(result("[]")) }
        val timing = TradeStream.Timing(declareInterval = 10.milliseconds, retry = { 50.milliseconds })
        monitor = Monitor(
            server.client,
            TradeStream(server.socketUrl, server.http, server.tokens, timing),
            StockCatalog(folder.root, server.client::listedStocks),
            watched,
            now = { now },
        )
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `보유와 관심 종목을 채우고 토큰 하나로 실시간까지 연결한다`() = running {
        live()
        assertRate("0.0055866", quote("005930"))
        assertRate("0.05", quote("AAPL"))
        eventually { monitor.indices.value.fresh && monitor.usdKrw.value.fresh }
        val (kospi, kosdaq) = monitor.indices.value.value!!
        assertRate("0.01", kospi.changeRate)
        assertRate("-0.01", kosdaq.changeRate)
        assertEquals(BigDecimal("1375"), monitor.usdKrw.value.value)
        val holdings = monitor.holdings.value.value!!
        assertEquals(BigDecimal("218.43"), holdings.profitLoss.amountAfterCost.usd)
        assertEquals(1, server.issued.get())
    }

    @Test
    fun `체결로 가격이 바뀌고 거래일이 넘어가면 기준 종가를 새로 받는다`() = running {
        live()
        assertRate("0.0055866", quote("005930"))
        trade("73032", "2026-03-25T10:00:00+09:00")
        val traded = quote("005930") { it.price == BigDecimal("73032") }
        assertRate("0.02", traded)
        assertEquals(Instant.parse("2026-03-25T01:00:00Z"), traded.time)
        // 26일이 되면 25일 종가가 기준이다.
        trade("49999.5", "2026-03-26T08:00:01+09:00")
        assertRate("-0.5", quote("005930") { it.price == BigDecimal("49999.5") && it.changeRate != null })
    }

    @Test
    fun `늦게 도착한 옛 시세로 새 체결을 덮지 않는다`() = running {
        live()
        trade("80000", "2026-03-25T10:00:00+09:00")
        quote("005930") { it.price == BigDecimal("80000") }
        trade("70000", "2026-03-25T09:59:59+09:00")
        val before = server.requests.count { it == "/api/v1/prices" }
        watched.value += Stock("000660", "SK하이닉스", Country.KR)
        eventually { server.requests.count { it == "/api/v1/prices" } > before }
        quote("000660")
        assertEquals(BigDecimal("80000"), quote("005930").price)
    }

    @Test
    fun `다시 연결되면 REST로 채운 뒤에 실시간으로 표시한다`() = running {
        live()
        server.handshakeStatus = 503
        server.sockets.last().socket.close(1001, null)
        eventually { monitor.connection.value == Connection.Disconnected }
        krPrice = "75000" to "2026-03-25T11:00:00+09:00"
        server.handshakeStatus = null
        live()
        assertEquals(BigDecimal("75000"), quote("005930").price)
    }

    @Test
    fun `화면에서 벗어나면 모두 멈추고 돌아오면 다시 채운다`() = runBlocking {
        val job = start()
        live()
        eventually { monitor.holdings.value.fresh }
        job.cancelAndJoin()
        eventually { server.sockets.all { it.closed } }
        assertEquals(Connection.Connecting, monitor.connection.value)
        assertFalse(monitor.holdings.value.fresh)
        delay(200)
        val stopped = server.requests.size
        delay(1_500)
        assertEquals(stopped, server.requests.size)

        krPrice = "75000" to "2026-03-25T11:00:00+09:00"
        val again = start()
        live()
        assertEquals(BigDecimal("75000"), quote("005930").price)
        assertEquals(1, server.issued.get())
        again.cancelAndJoin()
    }

    @Test
    fun `키가 틀리면 모두 멈추고 발급을 되풀이하지 않는다`() {
        server.tokenReply = { json("""{"error":"invalid_client"}""", 401) }
        running {
            eventually { (monitor.connection.value as? Connection.Blocked)?.error is TossException.InvalidCredentials }
            delay(1_500)
            assertEquals(1, server.issued.get())
            server.tokenReply = null
            monitor.restart()
            live()
        }
    }

    @Test
    fun `조회만 실패하면 마지막 값을 남기고 멈춘 값으로 표시한다`() {
        server.replies["/api/v1/holdings"] = { json("""{"error":{"code":"maintenance"}}""", 500) }
        running {
            live()
            eventually { monitor.holdings.value.error is TossException.Api }
            assertFalse(monitor.holdings.value.fresh)
        }
    }

    @Test
    fun `없는 종목이 섞여도 나머지 시세는 받는다`() {
        watched.value += Stock("GONE", "상장폐지", Country.KR)
        running {
            live()
            assertRate("0.0055866", quote("005930"))
        }
    }

    @Test
    fun `며칠 만에 돌아와 새 달력을 받지 못하면 등락률을 비운다`() = runBlocking {
        val job = start()
        live()
        quote("005930")
        job.cancelAndJoin()

        now = Instant.parse("2026-03-27T01:00:00Z")
        krPrice = "75000" to "2026-03-27T10:00:00+09:00"
        server.replies["/api/v1/candles"] = {
            json(result(candlePage(listOf(
                candle("2026-03-26T00:00:00+09:00", "60000"),
                candle("2026-03-25T00:00:00+09:00", "50000"),
            ))))
        }
        server.replies["/api/v1/market-calendar/KR"] = { json("{}", 500) }
        val again = start()
        live()
        quote("005930") { it.price == BigDecimal("75000") }
        delay(500)
        assertNull(quote("005930") { true }.changeRate)

        server.replies["/api/v1/market-calendar/KR"] = {
            json(result(page(krDay("2026-03-26"), krDay("2026-03-27"), krDay("2026-03-30"))))
        }
        assertRate("0.25", quote("005930"))
        again.cancelAndJoin()
    }

    @Test
    fun `장 시작 전에 지수의 시각이 있으면 전 영업일의 등락률을 보인다`() = beforeOpen("\"2026-03-24T15:30:00+09:00\"")

    @Test
    fun `장 시작 전에 지수의 시각이 없어도 전 영업일의 등락률을 보인다`() = beforeOpen("null")

    private fun beforeOpen(timestamp: String) {
        now = Instant.parse("2026-03-24T17:07:00Z") // 한국 시각 25일 02:07
        server.replies["/api/v1/market-indicators/prices"] = {
            json(result("""[{"symbol":"KOSPI","timestamp":$timestamp,"lastPrice":"2020"}]"""))
        }
        server.replies["/api/v1/market-indicators/KOSPI/candles"] = {
            json(result(candlePage(listOf(
                candle("2026-03-24T09:00:00+09:00", "2020"),
                candle("2026-03-23T09:00:00+09:00", "2000"),
                candle("2026-03-20T09:00:00+09:00", "1000"),
            ))))
        }
        running {
            eventually { monitor.indices.value.fresh }
            assertRate("0.01", monitor.indices.value.value!!.single().changeRate)
        }
    }

    @Test
    fun `시각이 없는 종목 시세는 받은 때의 거래일로 계산하고 새 체결을 막지 않는다`() {
        now = Instant.parse("2026-03-25T14:00:00Z") // 한국 시각 25일 23:00
        krPrice = "72000" to null
        running {
            live()
            assertRate("0.0055866", quote("005930"))
            // 받은 때보다 이른 체결이어도 순서 비교에 받은 시각을 쓰지 않으므로 반영한다.
            trade("73032", "2026-03-25T19:59:00+09:00")
            assertRate("0.02", quote("005930") { it.price == BigDecimal("73032") })
        }
    }

    @Test
    fun `지수 일봉을 한 번 비어 있게 받아도 다음 조회에서 등락률을 채운다`() {
        val candles = server.replies.getValue("/api/v1/market-indicators/KOSPI/candles")
        server.replies["/api/v1/market-indicators/KOSPI/candles"] = { json(result(candlePage(emptyList()))) }
        running {
            eventually { monitor.indices.value.fresh }
            assertNull(monitor.indices.value.value!!.first().changeRate)
            server.replies["/api/v1/market-indicators/KOSPI/candles"] = candles
            monitor.restart()
            eventually("index rate") { monitor.indices.value.value!!.first().changeRate != null }
        }
    }

    @Test
    fun `지수도 옛 달력으로는 등락률을 계산하지 않는다`() = runBlocking {
        val job = start()
        eventually { monitor.indices.value.fresh }
        job.cancelAndJoin()
        now = Instant.parse("2026-03-27T01:00:00Z")
        server.replies["/api/v1/market-calendar/KR"] = { json("{}", 500) }
        server.replies["/api/v1/market-indicators/prices"] = {
            json(result("""[{"symbol":"KOSPI","timestamp":"2026-03-27T10:00:00+09:00","lastPrice":"2100"}]"""))
        }
        val again = start()
        eventually { monitor.indices.value.fresh }
        assertEquals(BigDecimal("2100"), monitor.indices.value.value!!.single().price)
        assertNull(monitor.indices.value.value!!.single().changeRate)
        again.cancelAndJoin()
    }

    @Test
    fun `한쪽 달력을 받지 못해도 다른 시장의 등락률은 계산한다`() {
        server.replies["/api/v1/market-calendar/KR"] = { json("{}", 500) }
        running {
            live()
            assertRate("0.05", quote("AAPL"))
            assertNull(quote("005930") { true }.changeRate)
        }
    }

    @Test
    fun `계좌 조회에 실패하면 이유를 알리고 풀리면 이어서 받는다`() {
        val accounts = server.replies.getValue("/api/v1/accounts")
        server.replies["/api/v1/accounts"] = { json("""{"error":{"code":"maintenance"}}""", 500) }
        running {
            eventually { (monitor.holdings.value.error as? TossException.Api)?.code == "maintenance" }
            server.replies["/api/v1/accounts"] = accounts
            eventually { monitor.holdings.value.fresh && monitor.holdings.value.error == null }
        }
    }

    @Test
    fun `시세 화면에서는 등락률의 기준 종가와 당일 1분봉만 받고, 다른 화면에서는 당일 1분봉을 받지 않는다`() = running {
        val asked = CopyOnWriteArrayList<String>()
        val reply = server.replies.getValue("/api/v1/candles")
        server.replies["/api/v1/candles"] = { request ->
            asked += "${request.url.queryParameter("interval")} ${request.url.queryParameter("count")}"
            reply(request)
        }
        val target = ChartTarget("005930", Country.KR, ChartInterval.DAY)
        monitor.show(Screen.QUOTES, CardView(), cards, target)
        live()
        assertRate("0.05", quote("AAPL"))
        eventually { monitor.dayCharts.state.value.values.count { it.fresh } == 2 }
        assertEquals(setOf("1d 3", "1m 200"), asked.toSet())
        assertEquals(quote("AAPL").day, monitor.dayCharts.state.value.getValue("AAPL").day)
        assertTrue(server.requests.none { it.endsWith("/investor-trading") })

        monitor.show(Screen.CARDS, CardView(), cards, target)
        eventually { server.requests.any { it.endsWith("/investor-trading") } }
        assertNull(monitor.chart.state.value.target)
        // 카드에 고르지 않은 보유 종목의 기록은 받지 않는다.
        eventually { monitor.histories.state.value["005930"]?.bars?.fresh == true }
        delay(500)
        assertEquals(setOf("005930"), monitor.histories.state.value.keys)
        eventually { monitor.dayCharts.state.value.values.none { it.fresh } }
        monitor.show(Screen.DETAIL, CardView(), cards, target)
        eventually { monitor.chart.state.value.target == target }
    }

    @Test
    fun `상세에서 종목을 추가하면 보던 차트가 그대로이고, 보던 종목을 지우면 비웠다가 다시 추가하면 받는다`() = running {
        val target = ChartTarget("005930", Country.KR, ChartInterval.DAY)
        monitor.show(Screen.DETAIL, CardView(), cards, target)
        eventually { monitor.chart.state.value.loaded }
        val before = monitor.chart.state.value

        watched.value += Stock("MSFT", "마이크로소프트", Country.US)
        monitor.show(Screen.DETAIL, CardView(), cards, target.copy())
        delay(200)
        assertSame(before.bars, monitor.chart.state.value.bars)

        monitor.show(Screen.DETAIL, CardView(), cards, null)
        eventually { monitor.chart.state.value.target == null }
        assertTrue(monitor.chart.state.value.bars.isEmpty())
        monitor.show(Screen.DETAIL, CardView(), cards, target)
        eventually { monitor.chart.state.value.let { it.target == target && it.loaded } }
    }

    private fun running(check: suspend () -> Unit) = runBlocking {
        val job = start()
        try {
            check()
        } finally {
            job.cancelAndJoin()
        }
    }

    private fun CoroutineScope.start(): Job = launch(Dispatchers.Default) { monitor.run() }

    private suspend fun live() = eventually("live") { monitor.connection.value == Connection.Live }

    private fun trade(price: String, time: String) = server.sockets.last().send(
        """{"type":"message","topic":"trade:kr:005930",
           "data":{"price":"$price","volume":"1","timestamp":"$time","currency":"KRW"}}""",
    )

    private suspend fun quote(symbol: String, matches: (Quote) -> Boolean = { it.changeRate != null }): Quote =
        withTimeout(10_000) { monitor.quotes.first { quotes -> quotes[symbol]?.let(matches) == true } }.getValue(symbol)

    private fun assertRate(expected: String, quote: Quote) = assertRate(expected, quote.changeRate)

    private fun assertRate(expected: String, actual: BigDecimal?) =
        assertEquals(expected.toDouble(), actual!!.toDouble(), 1e-6)

    private fun result(body: String) = """{"result":$body}"""

    /** 25일 봉은 [current], 24일 봉은 [previous]. */
    private fun candles(current: String, previous: String, time: String = "00:00") = candlePage(
        listOf(candle("2026-03-25T$time:00+09:00", current), candle("2026-03-24T$time:00+09:00", previous)),
    )

    private companion object {
        /** 스펙의 보유 주식 예시에서 AAPL만 남긴 것. */
        const val HOLDINGS = """{"totalPurchaseAmount":{"krw":"0","usd":"1553"},
            "marketValue":{"amount":{"krw":"0","usd":"1785"},"amountAfterCost":{"krw":"0","usd":"1771.43"}},
            "profitLoss":{"amount":{"krw":"0","usd":"232"},"amountAfterCost":{"krw":"0","usd":"218.43"},
              "rate":"0.1494","rateAfterCost":"0.1406"},
            "dailyProfitLoss":{"amount":{"krw":"0","usd":"25"},"rate":"0.0142"},
            "items":[{"symbol":"AAPL","name":"Apple Inc.","marketCountry":"US","currency":"USD","quantity":"10",
              "lastPrice":"178.5","averagePurchasePrice":"155.3",
              "marketValue":{"purchaseAmount":"1553","amount":"1785","amountAfterCost":"1771.43"},
              "profitLoss":{"amount":"232","amountAfterCost":"218.43","rate":"0.1494","rateAfterCost":"0.1406"},
              "dailyProfitLoss":{"amount":"25","rate":"0.0142"},"cost":{"commission":"3.57","tax":null}}]}"""
    }
}
