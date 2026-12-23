package io.github.yong203.quant.monitor

import io.github.yong203.quant.FakeToss
import io.github.yong203.quant.candle
import io.github.yong203.quant.candlePage
import io.github.yong203.quant.eventually
import io.github.yong203.quant.json
import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.TossException
import io.github.yong203.quant.toss.TradeStream
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ChartTest {
    private val server = FakeToss()
    private val dispatcher = Dispatchers.Default.limitedParallelism(1)
    private val counts = CopyOnWriteArrayList<Int>()
    private val chart = Chart(
        server.client,
        tradingDay = { _, at -> at.atZone(Country.KR.zone).toLocalDate() },
        refreshEvery = 100.milliseconds,
    )

    /** 서버가 갖고 있는 봉의 시각과 종가. 오래된 순서. */
    @Volatile private var data: List<Pair<OffsetDateTime, Int>> = emptyList()
    @Volatile private var inclusiveCursor = true
    @Volatile private var respondOlder: (MockResponse) -> MockResponse = { it }
    @Volatile private var respond: (MockResponse) -> MockResponse = { it }

    @Before
    fun setUp() {
        server.replies["/api/v1/candles"] = { request ->
            val count = request.url.queryParameter("count")!!.toInt()
            val before = request.url.queryParameter("before")?.let(OffsetDateTime::parse)
            counts += count
            val eligible = data.filter { before == null || it.first <= before }
            val page = eligible.takeLast(count).reversed()
            val rest = eligible.dropLast(count)
            // 스펙 예시처럼 마지막 봉의 시각을 주거나, 그다음 봉의 시각을 준다.
            val next = if (rest.isEmpty()) null else if (inclusiveCursor) page.last().first else rest.last().first
            val body = candlePage(page.map { (time, close) -> candle("$time", "$close", volume = "10") }, next?.toString())
            val response = json("""{"result":$body}""")
            if (before == null) respond(response) else respondOlder(response)
        }
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `다음 위치가 마지막 봉과 겹쳐도 봉이 겹치거나 빠지지 않는다`() = pagesThrough(inclusive = true)

    @Test
    fun `다음 위치가 그다음 봉이어도 봉이 겹치거나 빠지지 않는다`() = pagesThrough(inclusive = false)

    private fun pagesThrough(inclusive: Boolean) {
        inclusiveCursor = inclusive
        data = minutes(950)
        running(MINUTE) {
            assertEquals(200, bars.size)
            while (chart.state.value.older != null) {
                val size = bars.size
                chart.loadOlder()
                eventually { bars.size > size || chart.state.value.older == null }
            }
            assertEquals(data.map { it.second }, bars.map { it.close.toInt() })
            assertEquals(bars.map { it.key }.distinct().sorted(), bars.map { it.key })
        }
    }

    @Test
    fun `체결로 진행 중인 봉을 움직이고 REST 값이 오면 맞춘다`() {
        data = minutes(3)
        running(MINUTE) {
            respond = { it.newBuilder().code(500).body("{}").build() }
            eventually { !chart.state.value.fresh }
            trade("500", data.last().first.minusSeconds(1))
            assertEquals(listOf(500, 500, 3, 10), bars.last().run { listOf(high, close, low, volume!!) }.map { it.toInt() })
            data = data.dropLast(1) + (data.last().first to 400)
            respond = { it }
            eventually { bars.last().close.toInt() == 400 && bars.last().high.toInt() == 400 }
        }
    }

    @Test
    fun `새 분이 시작되면 거래량 없는 봉을 만들고 REST가 오면 채운다`() {
        data = minutes(3)
        running(MINUTE) {
            val next = data.last().first
            trade("50", next)
            assertEquals(4, bars.size)
            assertNull(bars.last().volume)
            data = data + (next.plusMinutes(1) to 51)
            eventually { bars.last().volume == BigDecimal("10") }
            assertEquals(4, bars.size)
        }
    }

    @Test
    fun `새 거래일의 체결은 새 일봉을 만든다`() {
        data = days(3)
        running(DAY) {
            trade("50", data.last().first.plusDays(1).plusHours(9))
            assertEquals(4, bars.size)
            assertEquals(LocalDate.parse("2026-01-04").toEpochDay(), bars.last().key)
        }
    }

    @Test
    fun `조회하는 사이 온 체결을 응답이 지우지 않는다`() {
        data = minutes(3)
        running(MINUTE) {
            respond = { it.newBuilder().headersDelay(400, TimeUnit.MILLISECONDS).build() }
            val asked = counts.size
            eventually { counts.size > asked }
            trade("500", data.last().first.minusSeconds(1))
            respond = { it.newBuilder().code(500).body("{}").build() }
            eventually { !chart.state.value.fresh }
            assertEquals(500, bars.last().close.toInt())
        }
    }

    @Test
    fun `종목을 빠르게 바꾸면 늦게 온 이전 응답을 버린다`() {
        data = minutes(3)
        respond = { it.newBuilder().headersDelay(300, TimeUnit.MILLISECONDS).build() }
        running(null) {
            chart.select(MINUTE)
            eventually { counts.size == 1 }
            data = days(5)
            respond = { it }
            chart.select(DAY)
            eventually { chart.state.value.loaded }
            repeat(50) {
                assertEquals(DAY, chart.state.value.target)
                assertEquals(5, bars.size)
                delay(10)
            }
        }
    }

    @Test
    fun `멈추면 조회하지 않고 돌아오면 빈 구간을 이어 채운다`() = runBlocking {
        data = minutes(1000).take(500)
        chart.select(MINUTE)
        val job = start()
        eventually { chart.state.value.fresh }
        job.cancelAndJoin()
        assertFalse(chart.state.value.fresh)
        val asked = counts.size
        delay(300)
        assertEquals(asked, counts.size)

        data = minutes(1000)
        val again = start()
        eventually { chart.state.value.fresh }
        assertEquals((301..1000).toList(), bars.map { it.close.toInt() })
        again.cancelAndJoin()
    }

    @Test
    fun `너무 오래 비었으면 최신 봉부터 새로 받는다`() = runBlocking {
        data = minutes(3000).take(300)
        chart.select(MINUTE)
        val job = start()
        eventually { chart.state.value.fresh }
        job.cancelAndJoin()
        data = minutes(3000)
        val again = start()
        eventually { chart.state.value.fresh }
        assertEquals((2801..3000).toList(), bars.map { it.close.toInt() })
        chart.loadOlder()
        eventually { bars.size == 399 }
        assertEquals((2602..3000).toList(), bars.map { it.close.toInt() })
        again.cancelAndJoin()
    }

    @Test
    fun `수정주가가 바뀌면 옛 봉에 이어 붙이지 않는다`() {
        data = days(300)
        running(DAY) {
            chart.loadOlder()
            eventually { bars.size == 300 }
            data = data.map { (time, close) -> time to close + 10_000 }
            eventually { bars.all { it.close.toInt() > 10_000 } }
        }
    }

    @Test
    fun `비운 만큼만 받아 겹치는 봉이 하나여도 수정주가 변경을 알아챈다`() = runBlocking {
        data = days(100)
        chart.select(DAY)
        val job = start()
        eventually { chart.state.value.fresh }
        job.cancelAndJoin()
        // 최근 5개만 받으면 첫 봉이 마지막으로 받은 100번째 봉이다.
        data = days(104).map { (time, close) -> time to close + 10_000 }
        val again = start()
        eventually { chart.state.value.fresh }
        assertEquals((10_001..10_104).toList(), bars.map { it.close.toInt() })
        again.cancelAndJoin()
    }

    @Test
    fun `앞선 봉이 없는 신규 상장 종목도 이어서 갱신한다`() {
        data = days(1)
        running(DAY) {
            eventually { counts.size >= 4 }
            assertTrue(chart.state.value.fresh)
            // 처음에만 전체를 받고 그 뒤에는 최근 봉만 받는다.
            assertEquals(1, counts.count { it == 200 })
            data = days(2)
            eventually { bars.size == 2 }
        }
    }

    @Test
    fun `과거 봉을 받는 사이 새로 받아 위치가 바뀌면 새 위치에서 이어 받는다`() = reloadWhileLoadingOlder(days(301))

    @Test
    fun `과거 봉을 받는 사이 새로 받았으면 위치가 같아도 옛 응답을 버린다`() = reloadWhileLoadingOlder(days(300))

    private fun reloadWhileLoadingOlder(changed: List<Pair<OffsetDateTime, Int>>) {
        data = days(300)
        running(DAY) {
            respondOlder = { it.newBuilder().headersDelay(500, TimeUnit.MILLISECONDS).build() }
            val asked = counts.count { it == 200 }
            chart.loadOlder()
            eventually { counts.count { it == 200 } > asked }
            respondOlder = { it }
            data = changed.map { (time, close) -> time to close + 10_000 }
            eventually { bars.first().close.toInt() > 10_000 }
            eventually("older bars") { bars.size >= changed.size }
            assertEquals(data.map { it.second }, bars.map { it.close.toInt() })
        }
    }

    @Test
    fun `새로 받으면 과거 봉의 오류를 지운다`() {
        data = days(300)
        running(DAY) {
            respondOlder = { it.newBuilder().code(500).body("{}").build() }
            chart.loadOlder()
            eventually { chart.state.value.olderError != null }
            data = data.map { (time, close) -> time to close + 10_000 }
            eventually { bars.first().close.toInt() > 10_000 }
            assertNull(chart.state.value.olderError)
        }
    }

    @Test
    fun `빈 응답이 왔다가 다시 봉이 오면 처음부터 새로 받는다`() = emptyThenBack(days(300))

    @Test
    fun `봉이 하나뿐인 종목도 빈 응답 뒤에 다시 받는다`() = emptyThenBack(days(1))

    private fun emptyThenBack(all: List<Pair<OffsetDateTime, Int>>) {
        data = all
        running(DAY) {
            data = emptyList()
            eventually { bars.isEmpty() }
            data = all
            eventually { bars.isNotEmpty() }
            assertEquals(all.takeLast(200).map { it.second }, bars.map { it.close.toInt() })
            chart.loadOlder()
            eventually("older bars") { bars.size == all.size }
        }
    }

    @Test
    fun `조회에 실패하면 이유를 알리고 봉이 없으면 빈 채로 받은 것으로 한다`() {
        respond = { it.newBuilder().code(500).body("""{"error":{"code":"maintenance"}}""").build() }
        running(null) {
            chart.select(DAY)
            eventually { (chart.state.value.error as? TossException.Api)?.code == "maintenance" }
            assertFalse(chart.state.value.loaded)
            respond = { it }
            eventually { chart.state.value.loaded && chart.state.value.error == null }
            assertTrue(bars.isEmpty())
        }
    }

    private val bars get() = chart.state.value.bars

    private fun running(target: ChartTarget?, check: suspend () -> Unit) = runBlocking {
        chart.select(target)
        val job = start()
        try {
            if (target != null) eventually { chart.state.value.target == target && chart.state.value.loaded }
            check()
        } finally {
            job.cancelAndJoin()
        }
    }

    private fun CoroutineScope.start(): Job = launch(dispatcher) { chart.run() }

    private suspend fun trade(price: String, time: OffsetDateTime) = withContext(dispatcher) {
        chart.onTrade(TradeStream.Trade("005930", BigDecimal(price), time.toInstant()))
    }

    /** 종가가 1부터 1씩 오르는 봉. */
    private fun minutes(count: Int) = List(count) { START.plusMinutes(it.toLong()) to it + 1 }
    private fun days(count: Int) = List(count) { START.plusDays(it.toLong()) to it + 1 }

    private companion object {
        val START: OffsetDateTime = Instant.parse("2025-12-31T15:00:00Z").atZone(Country.KR.zone).toOffsetDateTime()
        val MINUTE = ChartTarget("005930", Country.KR, ChartInterval.MINUTE)
        val DAY = ChartTarget("005930", Country.KR, ChartInterval.DAY)
    }
}
