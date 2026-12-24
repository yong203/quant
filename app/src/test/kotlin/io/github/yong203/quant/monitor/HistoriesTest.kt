package io.github.yong203.quant.monitor

import io.github.yong203.quant.FakeToss
import io.github.yong203.quant.candle
import io.github.yong203.quant.candlePage
import io.github.yong203.quant.eventually
import io.github.yong203.quant.json
import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.TossException
import java.math.BigDecimal
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HistoriesTest {
    private val server = FakeToss()
    private var stocks = mapOf("005930" to Country.KR, "AAPL" to Country.US)
    private val counts = CopyOnWriteArrayList<String>()

    @Volatile private var day: DayState? = DayState(LocalDate.of(2026, 3, 25), finished = false)
    @Volatile private var closes = listOf("100", "90", "80")

    @Before
    fun setUp() {
        server.replies["/api/v1/candles"] = { request ->
            counts += "${request.url.queryParameter("symbol")} ${request.url.queryParameter("count")}"
            json(result(candlePage(closes.mapIndexed { index, close -> candle("2026-03-${25 - index}T00:00:00+09:00", close) })))
        }
        server.replies["/api/v1/stocks/005930/investor-trading"] = { json(result(FLOWS)) }
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `국내는 투자자별 기록까지 받고 개인이 비면 잠정치로 본다`() = running(histories()) { histories ->
        eventually { histories.allFresh() }
        val days = histories.of("005930")[Source.INVESTORS].value!!.items.map { it as TrendDay }
        assertEquals(listOf(true, false), days.map { it.confirmed })
        assertEquals(listOf(BigDecimal("12"), null), days.map { it.volume }) // 네 분류의 매수 합
        assertEquals(BigDecimal("-500"), days.last().values[Measure.FOREIGNER])
        assertEquals(BigDecimal("37900"), days.last().values[Measure.INSTITUTION])
        assertEquals(listOf(BigDecimal("1"), null), days.map { it.values[Measure.INDIVIDUAL] })
        assertEquals(listOf(BigDecimal("-7"), null), days.map { it.values[Measure.PENSION] })
        assertEquals(listOf(BigDecimal("0.5089"), null), days.map { it.values[Measure.FOREIGN_HOLDING] })
        assertTrue(histories.of("AAPL").trends.isEmpty())
        assertEquals(1, server.requests.count { it.endsWith("/investor-trading") })
    }

    @Test
    fun `같은 거래일에는 최근 봉만 받고 거래일이 바뀌면 모두 받는다`() = running(histories(refresh = 100.milliseconds)) {
        eventually { "AAPL 5" in counts }
        assertEquals("AAPL 200", counts.first { it.startsWith("AAPL") })
        day = DayState(LocalDate.of(2026, 3, 26), finished = false)
        eventually { counts.count { it == "AAPL 200" } == 2 }
    }

    @Test
    fun `장이 끝나면 간격을 기다리지 않고 다시 받는다`() = running(histories()) { histories ->
        eventually { histories.allFresh() }
        day = day!!.copy(finished = true)
        eventually { histories.feeds().all { it.value!!.finished } }
    }

    @Test
    fun `지난 종가가 바뀌었으면 수정주가가 섞이지 않게 모두 새로 받는다`() = running(histories(refresh = 100.milliseconds)) { histories ->
        eventually { histories.allFresh() }
        closes = listOf("50", "45", "40")
        eventually { counts.count { it == "AAPL 200" } == 2 }
        eventually { histories.of("AAPL").bars.value!!.items.map { it.close.toInt() } == listOf(40, 45, 50) }
    }

    @Test
    fun `한 조회가 실패해도 다른 항목과 다른 종목은 받고 풀리면 이어서 받는다`() {
        stocks = mapOf("005930" to Country.KR, "000660" to Country.KR, "AAPL" to Country.US)
        serveTrends("005930")
        serveTrends("000660")
        val path = "/api/v1/stocks/005930/short-selling"
        val serve = server.replies.getValue(path)
        server.replies[path] = { json("""{"error":{"code":"maintenance"}}""", 500) }
        running(histories(), Measure.entries) { histories ->
            eventually { histories.state.value["005930"]?.get(Source.SHORT_SELLING)?.error != null }
            eventually { histories.feeds().count { it.fresh } == 10 }
            val failed = histories.of("005930")
            assertEquals(listOf(Measure.SHORT_SELLING), Measure.entries.filter { failed.hasFailed(it.sources) })
            assertEquals(Measure.entries - Measure.SHORT_SELLING, Measure.entries.filter { failed.isFresh(it.sources) })
            assertTrue(failed[Source.SHORT_SELLING].error is TossException.Api)
            assertTrue(Measure.entries.none { histories.of("000660").hasFailed(it.sources) })
            server.replies[path] = serve
            eventually { histories.allFresh(Measure.entries) }
            assertFalse(histories.of("005930").hasFailed(Measure.SHORT_SELLING.sources))
        }
    }

    @Test
    fun `켠 항목에 쓰는 기록만 받는다`() {
        serveTrends("005930")
        val expected = mapOf(
            Measure.CHANGE to setOf("candles"),
            Measure.PENSION to setOf("investor-trading"),
            Measure.PROGRAM to setOf("candles", "investor-trading", "program-trades"),
            Measure.SHORT_SELLING to setOf("short-selling"),
            Measure.CREDIT to setOf("credit-trades"),
        )
        for ((measure, paths) in expected) {
            server.requests.clear()
            running(histories(), listOf(measure)) { histories ->
                eventually { histories.state.value["005930"]?.isFresh(measure.sources) == true }
                delay(50)
            }
            assertEquals(measure.title, paths, asked())
        }
    }

    @Test
    fun `항목을 켜면 바로 받고 끄면 멈추며 켜 둔 다른 항목은 다시 받지 않는다`() {
        stocks = mapOf("005930" to Country.KR)
        serveTrends("005930")
        running(histories(), listOf(Measure.PRICE, Measure.CREDIT)) { histories ->
            eventually { histories.allFresh(listOf(Measure.PRICE, Measure.CREDIT)) }
            assertEquals(setOf("candles", "credit-trades"), asked())
            server.requests.clear()
            histories.show(stocks, listOf(Measure.PRICE, Measure.SHORT_SELLING).flatMap { it.sources })
            eventually { histories.state.value.getValue("005930")[Source.SHORT_SELLING].fresh }
            eventually { !histories.of("005930")[Source.CREDIT].fresh }
            assertEquals(setOf("short-selling"), asked())
            // 다시 켜면 1시간 간격을 기다리지 않는다.
            histories.show(stocks, listOf(Measure.PRICE, Measure.SHORT_SELLING, Measure.CREDIT).flatMap { it.sources })
            eventually { histories.of("005930")[Source.CREDIT].fresh }
            assertEquals(1, server.requests.count { it.endsWith("/short-selling") })
            assertEquals(0, server.requests.count { it.endsWith("/candles") })
        }
    }

    @Test
    fun `고른 종목만 받고, 새로 켜면 바로 받으며 켜 둔 다른 종목은 다시 받지 않는다`() {
        val both = stocks
        stocks = both - "AAPL"
        running(histories()) { histories ->
            eventually { histories.allFresh() }
            assertEquals(listOf("005930 200"), counts.toList())
            assertEquals(setOf("005930"), histories.state.value.keys)
            stocks = both
            histories.show(both, DEFAULT_MEASURES.flatMap { it.sources })
            eventually { histories.allFresh() }
            assertEquals(listOf("005930 200", "AAPL 200"), counts.toList())
            assertEquals(1, server.requests.count { it.endsWith("/investor-trading") })
        }
    }

    @Test
    fun `종목을 끄면 멈추고, 다시 켜면 간격을 기다리지 않고 최근 것만 받는다`() = running(histories()) { histories ->
        val sources = DEFAULT_MEASURES.flatMap { it.sources }
        eventually { histories.allFresh() }
        histories.show(stocks - "AAPL", sources)
        eventually { !histories.of("AAPL").bars.fresh }
        assertTrue(histories.of("005930").bars.fresh)
        assertEquals(3, histories.of("AAPL").bars.value!!.items.size)
        histories.show(stocks, sources)
        eventually { histories.allFresh() }
        assertEquals(listOf("AAPL 200", "AAPL 5"), counts.filter { it.startsWith("AAPL") })
        assertEquals(1, counts.count { it.startsWith("005930") })
    }

    @Test
    fun `고른 종목이 없으면 받지 않는다`() {
        stocks = emptyMap()
        running(histories()) {
            delay(300)
            assertTrue(server.requests.isEmpty())
        }
    }

    @Test
    fun `장중에 바뀌지 않는 기록은 드물게 받는다`() {
        stocks = mapOf("005930" to Country.KR)
        serveTrends("005930")
        running(histories(refresh = 50.milliseconds, rare = 1.hours), Measure.entries) {
            eventually { server.requests.count { it.endsWith("/program-trades") } >= 4 }
            assertEquals(1, server.requests.count { it.endsWith("/short-selling") })
            assertEquals(1, server.requests.count { it.endsWith("/credit-trades") })
        }
    }

    @Test
    fun `프로그램은 차익과 비차익을 더하고 오늘 것은 장이 끝나야 확정이다`() {
        stocks = mapOf("005930" to Country.KR)
        serveTrends("005930")
        running(histories(), Measure.entries) { histories ->
            fun days(source: Source) = histories.of("005930")[source].value!!.items.map { it as TrendDay }
            eventually { histories.allFresh(Measure.entries) }
            assertEquals(listOf(BigDecimal("30"), BigDecimal("-5")), days(Source.PROGRAM).map { it.values[Measure.PROGRAM] })
            assertEquals(listOf(true, false), days(Source.PROGRAM).map { it.confirmed })
            assertEquals(listOf(BigDecimal("0.03215"), null), days(Source.SHORT_SELLING).map { it.values[Measure.SHORT_SELLING] })
            assertEquals(listOf(null, BigDecimal("0.0042")), days(Source.CREDIT).map { it.values[Measure.CREDIT] })
            day = day!!.copy(finished = true)
            eventually { days(Source.PROGRAM).all { it.confirmed } }
        }
    }

    @Test
    fun `긴 기간은 이어 받고 다 받은 뒤에는 최근 것만 받는다`() {
        val asked = servePages(days = 400)
        val serve = server.replies.getValue("/api/v1/candles")
        val firstSeen = CountDownLatch(1)
        server.replies["/api/v1/candles"] = { request ->
            if (request.url.queryParameter("before") != null) firstSeen.await(10, TimeUnit.SECONDS)
            serve(request)
        }
        val serveFlows = server.replies.getValue(FLOWS_PATH)
        server.replies[FLOWS_PATH] = { request ->
            if (request.url.queryParameter("until") != null) firstSeen.await(10, TimeUnit.SECONDS)
            serveFlows(request)
        }
        running(histories(refresh = 100.milliseconds)) { histories ->
            // 이어 받기 전에도 첫 묶음은 보인다.
            eventually { histories.sizes() == listOf(200, 100) }
            firstSeen.countDown()
            eventually { asked.count { it.startsWith("flows 5 ") } >= 2 }
            eventually { asked.count { it.startsWith("bars 5 ") } >= 2 }
            val history = histories.of("005930")
            assertTrue(histories.feeds().all { it.value!!.older == null })
            val days = (259 downTo 0).map { LAST.minusDays(it.toLong()).toEpochDay() }
            assertEquals(days, history.bars.value!!.items.map { it.key })
            assertEquals(days, history[Source.INVESTORS].value!!.items.map { it.key })
            assertEquals(listOf("bars 200 null", "bars 60 2025-09-06", "bars 5 null"), asked.filter { it.startsWith("bars") }.distinct())
            assertEquals(
                listOf("flows 100 null", "flows 100 2025-12-15", "flows 60 2025-09-06", "flows 5 null"),
                asked.filter { it.startsWith("flows") }.distinct(),
            )
        }
    }

    @Test
    fun `이어 받다 실패하면 받은 만큼만 두고 풀리면 실패한 곳부터 잇는다`() {
        val asked = servePages(days = 400)
        val serve = server.replies.getValue(FLOWS_PATH)
        var broken = true
        server.replies[FLOWS_PATH] = { request ->
            if (broken && request.url.queryParameter("until") == "2025-09-06") json("{}", 500) else serve(request)
        }
        running(histories()) { histories ->
            eventually { histories.state.value["005930"]?.get(Source.INVESTORS)?.error != null }
            val failed = histories.of("005930")[Source.INVESTORS]
            assertFalse(failed.fresh)
            assertEquals(200, failed.value!!.items.size)
            assertEquals("2025-09-06", failed.value.older)
            broken = false
            eventually { histories.allFresh() && histories.sizes() == listOf(260, 260) }
            assertEquals(1, asked.count { it == "flows 100 null" })
        }
    }

    @Test
    fun `상장한 지 얼마 안 된 종목은 있는 만큼 받고 끝낸다`() {
        servePages(days = 230)
        running(histories()) { histories ->
            eventually { histories.sizes() == listOf(230, 230) && histories.feeds().all { it.value!!.older == null } }
        }
    }

    @Test
    fun `계기판이 보이지 않으면 받지 않고 다시 보이면 바로 받는다`() = running(histories(refresh = 50.milliseconds)) { histories ->
        eventually { histories.allFresh() }
        histories.show(stocks, emptyList())
        eventually { histories.feeds().none { it.fresh } }
        delay(200)
        val stopped = counts.size
        delay(1_500)
        assertEquals(stopped, counts.size)
        histories.show(stocks, DEFAULT_MEASURES.flatMap { it.sources })
        eventually { histories.allFresh() }
        assertTrue(counts.size > stopped)
    }

    @Test
    fun `거래일을 모르면 받지 않는다`() {
        day = null
        running(histories()) {
            delay(300)
            assertTrue(counts.isEmpty())
        }
    }

    private fun histories(refresh: Duration = 1.hours, rare: Duration = refresh) = Histories(
        server.client,
        { day },
        spacing = 1.milliseconds,
        openRefresh = refresh,
        closedRefresh = refresh,
        rareRefresh = rare,
    )

    private fun Histories.of(symbol: String) = state.value.getValue(symbol)

    private fun Histories.feeds(): List<Feed<Daily<*>>> = state.value.values.flatMap { listOf(it.bars) + it.trends.values }

    /** 모든 종목에서 [measures]에 쓰는 기록을 다 받았는지. */
    private fun Histories.allFresh(measures: List<Measure> = DEFAULT_MEASURES) = stocks.all { (symbol, country) ->
        measures.filter { it.covers(country) }.all { state.value[symbol]?.isFresh(it.sources) == true }
    }

    /** 005930의 봉과 투자자별 기록의 개수. */
    private fun Histories.sizes() = state.value["005930"]?.let { history ->
        listOf(Source.BARS, Source.INVESTORS).map { history[it].value?.items?.size }
    }

    /** 요청한 경로의 마지막 부분. */
    private fun asked() = server.requests.map { it.substringAfterLast('/') }.toSet()

    private fun running(
        histories: Histories,
        measures: List<Measure> = DEFAULT_MEASURES,
        check: suspend (Histories) -> Unit,
    ) = runBlocking {
        histories.show(stocks, measures.flatMap { it.sources })
        val job = launch(Dispatchers.Default) { histories.run() }
        try {
            check(histories)
        } finally {
            job.cancelAndJoin()
        }
    }

    private fun serveTrends(symbol: String) {
        val bodies = mapOf("investor-trading" to FLOWS, "program-trades" to PROGRAM, "short-selling" to SHORT, "credit-trades" to CREDIT)
        for ((name, body) in bodies) server.replies["/api/v1/stocks/$symbol/$name"] = { json(result(body)) }
    }

    /** 005930 하나만 두고 [days]일치를 요청한 개수와 위치대로 나눠 준다. 받은 요청을 돌려준다. */
    private fun servePages(days: Int): List<String> {
        stocks = mapOf("005930" to Country.KR)
        val asked = CopyOnWriteArrayList<String>()
        fun page(request: RecordedRequest, name: String, cursor: String): Pair<List<LocalDate>, LocalDate?> {
            val from = request.url.queryParameter(cursor)?.take(10)
            val count = request.url.queryParameter("count")!!.toInt()
            asked += "$name $count $from"
            val all = (0 until days).map { LAST.minusDays(it.toLong()) }.filter { from == null || it <= LocalDate.parse(from) }
            return all.take(count) to all.getOrNull(count)
        }
        server.replies["/api/v1/candles"] = { request ->
            val (dates, next) = page(request, "bars", "before")
            json(result(candlePage(dates.map { candle("${it}T00:00:00+09:00", "100") }, next?.let { "${it}T00:00:00+09:00" })))
        }
        server.replies[FLOWS_PATH] = { request ->
            val (dates, next) = page(request, "flows", "until")
            val volume = """{"buyVolume":"2","sellVolume":"1","netBuyVolume":"1"}"""
            val records = dates.joinToString(",") {
                """{"date":"$it","individual":$volume,"foreigner":$volume,"institution":$volume,"otherCorporation":$volume}"""
            }
            json(result("""{"nextUntil":${next?.let { "\"$it\"" }},"records":[$records]}"""))
        }
        return asked
    }

    private fun result(body: String) = """{"result":$body}"""

    private companion object {
        const val FLOWS_PATH = "/api/v1/stocks/005930/investor-trading"
        val LAST: LocalDate = LocalDate.of(2026, 3, 25)
        const val FLOWS = """{"nextUntil":null,"records":[
            {"date":"2026-03-25","updatedAt":"2026-03-25T11:20:00+09:00","individual":null,
             "foreigner":{"buyVolume":"100","sellVolume":"600","netBuyVolume":"-500"},
             "institution":{"buyVolume":"1953200","sellVolume":"1915300","netBuyVolume":"37900","breakdown":null}},
            {"date":"2026-03-24","updatedAt":"2026-03-24T17:29:12+09:00",
             "individual":{"buyVolume":"2","sellVolume":"1","netBuyVolume":"1"},
             "foreigner":{"buyVolume":"2","sellVolume":"1","netBuyVolume":"1"},
             "institution":{"buyVolume":"3","sellVolume":"1","netBuyVolume":"2",
              "breakdown":{"pensionFund":{"buyVolume":"1","sellVolume":"8","netBuyVolume":"-7"}}},
             "foreignerHolding":{"holdingQuantity":"1","limitQuantity":"2","holdingRate":"0.5089"},
             "otherCorporation":{"buyVolume":"5","sellVolume":"1","netBuyVolume":"4"}}]}"""
        const val PROGRAM = """{"nextUntil":null,"records":[
            {"date":"2026-03-25","arbitrage":{"buyVolume":"5","sellVolume":"0","netBuyVolume":"5"},
             "nonArbitrage":{"buyVolume":"0","sellVolume":"10","netBuyVolume":"-10"}},
            {"date":"2026-03-24","arbitrage":{"buyVolume":"10","sellVolume":"0","netBuyVolume":"10"},
             "nonArbitrage":{"buyVolume":"20","sellVolume":"0","netBuyVolume":"20"}}]}"""
        const val SHORT = """{"nextUntil":null,"records":[
            {"date":"2026-03-25","shortSellingVolume":"5","shortSellingVolumeRate":null},
            {"date":"2026-03-24","shortSellingVolume":"5","shortSellingVolumeRate":"0.03215"}]}"""
        const val CREDIT = """{"nextUntil":null,"records":[
            {"date":"2026-03-24","marginLoan":{"balanceQuantity":"5","balanceRate":"0.0042"},"stockLoan":null},
            {"date":"2026-03-23","marginLoan":null}]}"""
    }
}
