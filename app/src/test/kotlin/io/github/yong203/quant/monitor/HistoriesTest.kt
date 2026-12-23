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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HistoriesTest {
    private val server = FakeToss()
    private val stocks = MutableStateFlow(mapOf("005930" to Country.KR, "AAPL" to Country.US))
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
        eventually { histories.state.value.values.count { it.fresh } == 2 }
        val flows = histories.state.value.getValue("005930").value!!.flows!!
        assertEquals(listOf(true, false), flows.map { it.confirmed })
        assertEquals(listOf(BigDecimal("12"), null), flows.map { it.volume }) // 네 분류의 매수 합
        assertEquals(BigDecimal("-500"), flows.last().foreigner)
        assertEquals(BigDecimal("37900"), flows.last().institution)
        assertNull(histories.state.value.getValue("AAPL").value!!.flows)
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
        eventually { histories.state.value.values.count { it.fresh } == 2 }
        day = day!!.copy(finished = true)
        eventually { histories.state.value.values.all { it.value!!.finished } }
    }

    @Test
    fun `지난 종가가 바뀌었으면 수정주가가 섞이지 않게 모두 새로 받는다`() = running(histories(refresh = 100.milliseconds)) { histories ->
        eventually { histories.state.value.values.count { it.fresh } == 2 }
        closes = listOf("50", "45", "40")
        eventually { counts.count { it == "AAPL 200" } == 2 }
        eventually { histories.state.value.getValue("AAPL").value!!.bars.map { it.close.toInt() } == listOf(40, 45, 50) }
    }

    @Test
    fun `한 종목이 실패해도 다른 종목은 받고 풀리면 이어서 받는다`() {
        stocks.value = mapOf("005930" to Country.KR, "AAPL" to Country.US)
        server.replies["/api/v1/stocks/005930/investor-trading"] = { json("""{"error":{"code":"maintenance"}}""", 500) }
        running(histories()) { histories ->
            eventually { histories.state.value["AAPL"]?.fresh == true }
            val failed = histories.state.value.getValue("005930")
            assertTrue(failed.error is TossException.Api)
            assertFalse(failed.fresh)
            assertEquals(3, failed.value!!.bars.size) // 받은 봉은 보인다.
            server.replies["/api/v1/stocks/005930/investor-trading"] = { json(result(FLOWS)) }
            eventually { histories.state.value.getValue("005930").let { it.fresh && it.error == null } }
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
        running(histories(refresh = 100.milliseconds)) { histories ->
            // 이어 받기 전에도 첫 묶음은 보인다.
            eventually { histories.state.value["005930"]?.value?.let { it.bars.size == 200 && it.flows!!.size == 100 } == true }
            firstSeen.countDown()
            eventually { asked.count { it.startsWith("flows 5 ") } >= 2 }
            val history = histories.state.value.getValue("005930").value!!
            assertTrue(history.complete)
            val days = (259 downTo 0).map { LAST.minusDays(it.toLong()).toEpochDay() }
            assertEquals(days, history.bars.map { it.key })
            assertEquals(days, history.flows!!.map { it.day })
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
            eventually { histories.state.value["005930"]?.error != null }
            val failed = histories.state.value.getValue("005930")
            assertFalse(failed.fresh)
            assertFalse(failed.value!!.complete)
            assertEquals(200, failed.value.flows!!.size)
            broken = false
            eventually { histories.state.value.getValue("005930").let { it.fresh && it.value!!.complete } }
            assertEquals(260, histories.state.value.getValue("005930").value!!.flows!!.size)
            assertEquals(1, asked.count { it == "flows 100 null" })
        }
    }

    @Test
    fun `상장한 지 얼마 안 된 종목은 있는 만큼 받고 끝낸다`() {
        servePages(days = 230)
        running(histories()) { histories ->
            eventually { histories.state.value["005930"]?.value?.complete == true }
            val history = histories.state.value.getValue("005930").value!!
            assertEquals(listOf(230, 230), listOf(history.bars.size, history.flows!!.size))
        }
    }

    @Test
    fun `계기판이 보이지 않으면 받지 않고 다시 보이면 바로 받는다`() = running(histories(refresh = 50.milliseconds)) { histories ->
        eventually { histories.state.value.values.count { it.fresh } == 2 }
        histories.show(false)
        eventually { histories.state.value.values.none { it.fresh } }
        delay(200)
        val stopped = counts.size
        delay(1_500)
        assertEquals(stopped, counts.size)
        histories.show(true)
        eventually { histories.state.value.values.count { it.fresh } == 2 }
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

    private fun histories(refresh: Duration = 1.hours) =
        Histories(server.client, stocks, { day }, spacing = 1.milliseconds, openRefresh = refresh, closedRefresh = refresh)

    private fun running(histories: Histories, check: suspend (Histories) -> Unit) = runBlocking {
        histories.show(true)
        val job = launch(Dispatchers.Default) { histories.run() }
        try {
            check(histories)
        } finally {
            job.cancelAndJoin()
        }
    }

    /** 005930 하나만 두고 [days]일치를 요청한 개수와 위치대로 나눠 준다. 받은 요청을 돌려준다. */
    private fun servePages(days: Int): List<String> {
        stocks.value = mapOf("005930" to Country.KR)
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
             "institution":{"buyVolume":"3","sellVolume":"1","netBuyVolume":"2"},
             "otherCorporation":{"buyVolume":"5","sellVolume":"1","netBuyVolume":"4"}}]}"""
    }
}
