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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
        assertEquals("AAPL 100", counts.first { it.startsWith("AAPL") })
        day = DayState(LocalDate.of(2026, 3, 26), finished = false)
        eventually { counts.count { it == "AAPL 100" } == 2 }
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
        eventually { counts.count { it == "AAPL 100" } == 2 }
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
    fun `카드가 보이지 않으면 받지 않고 값을 멈춘 것으로 둔다`() = running(histories(refresh = 50.milliseconds)) { histories ->
        eventually { histories.state.value.values.count { it.fresh } == 2 }
        histories.show(false)
        eventually { histories.state.value.values.none { it.fresh } }
        delay(200)
        val stopped = counts.size
        delay(1_500)
        assertEquals(stopped, counts.size)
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

    private fun result(body: String) = """{"result":$body}"""

    private companion object {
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
