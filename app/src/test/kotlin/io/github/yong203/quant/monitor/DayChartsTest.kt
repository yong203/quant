package io.github.yong203.quant.monitor

import io.github.yong203.quant.FakeToss
import io.github.yong203.quant.candle
import io.github.yong203.quant.candlePage
import io.github.yong203.quant.eventually
import io.github.yong203.quant.json
import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.TradeStream
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DayChartsTest {
    private val server = FakeToss()
    private val dispatcher = Dispatchers.Default.limitedParallelism(1)
    private val stocks = MutableStateFlow(mapOf("005930" to Country.KR))
    private val asked = CopyOnWriteArrayList<String>()
    private val today = LocalDate.of(2026, 3, 25)

    @Volatile private var day: DayState? = DayState(today, finished = false)

    /** 봉이 끝나는 시각과 종가. 오래된 순서. */
    @Volatile private var data: List<Pair<OffsetDateTime, Int>> = emptyList()
    @Volatile private var broken = emptySet<String>()
    @Volatile private var brokenOlder = false

    @Before
    fun setUp() {
        server.replies["/api/v1/candles"] = { request ->
            val symbol = request.url.queryParameter("symbol")!!
            val count = request.url.queryParameter("count")!!.toInt()
            val before = request.url.queryParameter("before")?.let(OffsetDateTime::parse)
            assertEquals("1m", request.url.queryParameter("interval"))
            asked += "$symbol $count ${before?.toLocalTime()}"
            val eligible = data.filter { before == null || it.first <= before }
            val page = eligible.takeLast(count).reversed()
            val next = eligible.dropLast(count).lastOrNull()?.first
            if (symbol in broken || brokenOlder && before != null) json("""{"error":{"code":"internal-error"}}""", 500)
            else json("""{"result":${candlePage(page.map { (time, close) -> candle("$time", "$close") }, next?.toString())}}""")
        }
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `그날 전체를 나눠 받고 전 거래일의 봉은 넣지 않는다`() {
        data = minutes("2026-03-24T08:01", 720) + minutes("2026-03-25T08:01", 450)
        running(charts()) { charts ->
            eventually { charts.of("005930")?.bars?.size == 450 }
            assertNull(charts.of("005930")!!.older)
            assertTrue(charts.of("005930")!!.fresh)
            assertEquals(at("2026-03-25T08:01").toEpochSecond() / 60, charts.of("005930")!!.bars.first().key)
            assertEquals(listOf("005930 200 null", "005930 200 12:10", "005930 200 08:50"), asked)
        }
    }

    @Test
    fun `모든 종목의 첫 묶음을 받은 뒤에 다음 묶음을 받는다`() {
        stocks.value = listOf("A", "B", "C").associateWith { Country.KR }
        data = minutes("2026-03-25T08:01", 450)
        // 서버에 닿는 순서가 보낸 순서와 같도록 간격을 둔다.
        running(charts(spacing = 50.milliseconds)) { charts ->
            eventually { stocks.value.keys.all { charts.of(it)?.bars?.size == 450 } }
            assertEquals(setOf("A 200 null", "B 200 null", "C 200 null"), asked.take(3).toSet())
        }
    }

    @Test
    fun `그 뒤로는 새로 생긴 봉만 이어 받고 빈 봉은 만들지 않는다`() {
        data = minutes("2026-03-25T08:01", 10)
        running(charts(refresh = 50.milliseconds)) { charts ->
            eventually { asked.size > 2 }
            assertEquals("005930 4 null", asked.last())
            data = data + (at("2026-03-25T08:17") to 500) // 6분 동안 거래가 없었다.
            eventually { charts.of("005930")!!.bars.size == 11 }
            val (before, last) = charts.of("005930")!!.bars.takeLast(2)
            assertEquals(7, last.key - before.key)
        }
    }

    @Test
    fun `체결로 마지막 봉을 움직이고, 거래일이 바뀌면 전날 봉을 버리고 새로 받는다`() {
        data = minutes("2026-03-25T08:01", 10)
        running(charts()) { charts ->
            eventually { charts.of("005930")?.fresh == true }
            trade(charts, "777", "2026-03-25T08:09:30")
            eventually { charts.of("005930")!!.bars.last().let { it.close == BigDecimal(777) && it.high == BigDecimal(777) } }
            assertEquals(10, charts.of("005930")!!.bars.size)

            data = data + minutes("2026-03-26T08:01", 1)
            day = DayState(today.plusDays(1), finished = false)
            trade(charts, "900", "2026-03-26T08:00:10")
            val opened = charts.of("005930")!!
            assertEquals(today.plusDays(1), opened.day)
            assertEquals(1, opened.bars.size)
            trade(charts, "1", "2026-03-25T19:59:59") // 전날의 늦은 체결
            assertEquals(1, charts.of("005930")!!.bars.size)
            eventually { charts.of("005930")!!.fresh }
            // 받는 사이의 체결은 마지막 봉의 고가에 남는다.
            assertEquals(BigDecimal(900), charts.of("005930")!!.bars.single().high)
        }
    }

    @Test
    fun `한 종목이 실패해도 나머지는 받고, 풀리면 이어서 받는다`() {
        stocks.value = mapOf("BAD" to Country.KR, "005930" to Country.KR)
        data = minutes("2026-03-25T08:01", 10)
        broken = setOf("BAD")
        running(charts()) { charts ->
            eventually { charts.of("005930")?.bars?.size == 10 && charts.of("BAD")?.fresh == false }
            assertNull(charts.of("BAD")!!.confirmed)
            broken = emptySet()
            eventually { charts.of("BAD")!!.bars.size == 10 }
        }
    }

    @Test
    fun `보이지 않으면 받지 않고, 다시 보이면 빈 구간을 이어 받는다`() {
        data = minutes("2026-03-25T08:01", 10)
        running(charts(refresh = 50.milliseconds)) { charts ->
            eventually { charts.of("005930")?.fresh == true }
            charts.show(false)
            eventually { !charts.of("005930")!!.fresh }
            delay(100)
            val stopped = asked.size
            trade(charts, "777", "2026-03-25T08:09:30")
            delay(300)
            assertEquals(stopped, asked.size)
            assertFalse(charts.of("005930")!!.bars.last().close == BigDecimal(777))

            now = at("2026-03-25T09:10").toInstant()
            data = minutes("2026-03-25T08:01", 70)
            charts.show(true)
            eventually { charts.of("005930")!!.bars.size == 70 }
            assertEquals("005930 65 null", asked[stopped])
        }
    }

    @Test
    fun `조회하는 사이 분이 넘어가거나 기기 시계가 느려도 갖고 있던 봉을 버리지 않는다`() {
        for (late in listOf(2, 30)) { // 여유분으로 이어질 때와 더 받아야 이어질 때
            data = minutes("2026-03-25T08:01", 450)
            now = at("2026-03-25T15:30").toInstant()
            running(charts(refresh = 50.milliseconds)) { charts ->
                eventually { charts.of("005930")?.let { it.bars.size == 450 && it.older == null } == true }
                val sizes = sizes(charts) {
                    data = minutes("2026-03-25T08:01", 450 + late)
                    eventually { charts.of("005930")!!.bars.size == 450 + late }
                }
                assertEquals(listOf(450, 450 + late), sizes)
            }
        }
    }

    @Test
    fun `이전 묶음만 계속 실패하면 간격을 늘려 다시 받고, 최근 봉은 계속 갱신한다`() {
        data = minutes("2026-03-25T08:01", 450)
        brokenOlder = true
        running(charts(refresh = 200.milliseconds)) { charts ->
            eventually { charts.of("005930")?.fresh == true }
            val fresh = CopyOnWriteArrayList<Boolean>()
            val job = launch { charts.state.collect { all -> all["005930"]?.let { fresh += it.fresh } } }
            delay(3_800)
            job.cancelAndJoin()
            assertEquals(setOf(true), fresh.toSet())
            // 처음, 1초 뒤, 다시 2초 뒤.
            assertEquals(3, asked.count { !it.endsWith("null") })
            assertTrue(asked.count { it.endsWith("null") } > 8)
            brokenOlder = false
            eventually { charts.of("005930")!!.bars.size == 450 }
        }
    }

    @Test
    fun `현재가의 시각보다 새로운 봉은 뺀다`() {
        val bars = (1L..5L).map { Bar(it, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, null) }
        val chart = DayChart(today, bars)
        fun last(time: Instant) = chart.barsUntil(time).lastOrNull()?.key
        assertEquals(3L, last(Instant.ofEpochSecond(179)))
        assertEquals(4L, last(Instant.ofEpochSecond(180))) // 정각의 체결은 다음 봉에 속한다.
        assertEquals(5L, last(Instant.ofEpochSecond(9_999)))
        assertNull(last(Instant.ofEpochSecond(-1)))
    }

    @Test
    fun `너무 오래 비었으면 이어질 때까지 갖고 있던 봉을 두고 한 번에 채운다`() {
        data = minutes("2026-03-25T08:01", 10)
        running(charts()) { charts ->
            eventually { charts.of("005930")?.fresh == true }
            charts.show(false)
            eventually { !charts.of("005930")!!.fresh }
            now = at("2026-03-25T15:00").toInstant()
            data = minutes("2026-03-25T08:01", 420)
            val sizes = sizes(charts) {
                charts.show(true)
                eventually { charts.of("005930")!!.bars.size == 420 }
            }
            assertEquals(listOf(10, 420), sizes)
            assertTrue(charts.of("005930")!!.bars.zipWithNext().all { (a, b) -> b.key - a.key == 1L })
        }
    }

    @Test
    fun `현재가가 전날에 멈췄으면 새 거래일의 봉을 지나 전날 전체를 받고, 그 뒤로는 다시 받지 않는다`() {
        day = DayState(today, finished = true)
        for ((newer, calls) in listOf(10 to 3, 250 to 4, 600 to 6)) {
            asked.clear()
            data = minutes("2026-03-24T08:01", 720) + minutes("2026-03-25T08:01", 450) + minutes("2026-03-26T08:01", newer)
            running(charts(refresh = 50.milliseconds)) { charts ->
                eventually("$newer") { charts.of("005930")?.let { it.bars.size == 450 && it.older == null } == true }
                assertEquals(at("2026-03-25T08:01").toEpochSecond() / 60, charts.of("005930")!!.bars.first().key)
                assertTrue(charts.of("005930")!!.fresh)
                delay(300)
                assertEquals(calls, asked.size)

                charts.show(false)
                eventually { !charts.of("005930")!!.fresh }
                charts.show(true)
                eventually { charts.of("005930")!!.fresh }
                assertEquals(calls, asked.size)
            }
        }
    }

    @Test
    fun `받던 중에 거래일이 넘어가도 전날의 빈 구간을 채우고 끝낸다`() {
        data = minutes("2026-03-25T08:01", 300)
        now = at("2026-03-25T13:00").toInstant()
        running(charts(refresh = 50.milliseconds)) { charts ->
            eventually { charts.of("005930")?.let { it.bars.size == 300 && it.older == null } == true }
            val sizes = sizes(charts) {
                data = minutes("2026-03-25T08:01", 450) + minutes("2026-03-26T08:01", 250)
                eventually { charts.of("005930")!!.bars.size == 450 }
            }
            assertEquals(listOf(300, 450), sizes)
            val done = asked.size
            delay(300)
            assertEquals(done, asked.size)
        }
    }

    @Test
    fun `거래일을 모르거나 그날의 봉이 없으면 비워 둔다`() {
        day = null
        data = minutes("2026-03-24T08:01", 10)
        running(charts()) { charts ->
            delay(200)
            assertTrue(asked.isEmpty())
            day = DayState(today, finished = false)
            eventually { charts.of("005930")?.fresh == true }
            assertTrue(charts.of("005930")!!.bars.isEmpty())
            assertNull(charts.of("005930")!!.confirmed)
        }
    }

    @Volatile private var now = at("2026-03-25T08:09").toInstant()

    private fun charts(refresh: Duration = 1.hours, spacing: Duration = 1.milliseconds) = DayCharts(
        server.client,
        stocks,
        quoteDay = { _, _ -> day },
        tradingDay = { _, at -> at.atZone(Country.KR.zone).toLocalDate() },
        now = { now },
        spacing = spacing,
        openRefresh = refresh,
        closedRefresh = refresh,
        idle = 20.milliseconds,
    )

    private fun running(charts: DayCharts, check: suspend CoroutineScope.(DayCharts) -> Unit) = runBlocking {
        charts.show(true)
        val job = launch(dispatcher) { charts.run() }
        try {
            check(charts)
        } finally {
            job.cancelAndJoin()
        }
    }

    private suspend fun trade(charts: DayCharts, price: String, time: String) = withContext(dispatcher) {
        charts.onTrade(TradeStream.Trade("005930", BigDecimal(price), Instant.parse("$time+09:00")))
    }

    /** [action]을 하는 동안 화면에 나온 봉의 개수. 거듭된 같은 수는 한 번만 센다. */
    private suspend fun CoroutineScope.sizes(charts: DayCharts, action: suspend () -> Unit): List<Int> {
        val sizes = CopyOnWriteArrayList(listOf(charts.of("005930")!!.bars.size))
        val job = launch(Dispatchers.Unconfined) { charts.state.collect { all -> sizes += all.getValue("005930").bars.size } }
        action()
        job.cancelAndJoin()
        return sizes.filterIndexed { index, size -> index == 0 || size != sizes[index - 1] }
    }

    private fun DayCharts.of(symbol: String) = state.value[symbol]

    private fun minutes(first: String, count: Int) = (0 until count).map { at(first).plusMinutes(it.toLong()) to 100 + it }

    private fun at(time: String): OffsetDateTime = OffsetDateTime.parse("$time:00+09:00")
}
