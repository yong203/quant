package io.github.yong203.quant.monitor

import java.math.BigDecimal
import java.time.LocalDate
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GaugesTest {
    private val today = LocalDate.of(2026, 3, 25)

    /** 1과 3이 번갈아 나오는 [count]개의 평균은 2, 표본 표준편차는 sqrt(count / (count - 1))이다. */
    private fun deviation(count: Int) = sqrt(count / (count - 1.0))

    @Test
    fun `표본 표준편차로 나눈다`() {
        // 평균 5, 제곱 편차의 합 32, 표본 분산 32/7
        assertEquals(4 / sqrt(32 / 7.0), score(9.0, listOf(2.0, 4.0, 4.0, 4.0, 5.0, 5.0, 7.0, 9.0)).z!!, 1e-12)
    }

    @Test
    fun `직전 거래일과 직접 비교한 위치를 0에서 100으로 나타낸다`() {
        val previous = (1..20).map { it.toDouble() }
        assertScore(position = 1.0, level = 100, score(21.0, previous))
        assertScore(position = 0.0, level = 0, score(0.0, previous))
        assertScore(position = 0.9, level = 90, score(18.5, previous))
        assertScore(position = 0.5, level = 50, score(10.5, previous))
    }

    @Test
    fun `같은 날은 절반으로 센다`() {
        val previous = (1..20).map { it.toDouble() }
        assertScore(position = 19.5 / 20, level = 98, score(20.0, previous)) // 최고와 동점
        assertScore(position = 0.5 / 20, level = 3, score(1.0, previous)) // 최저와 동점
    }

    @Test
    fun `0과 100은 모든 날보다 낮거나 높을 때만 나온다`() {
        assertEquals(100, score(240, 0, 240, null).level)
        assertEquals(99, score(239, 0, 240, null).level) // 99.8
        assertEquals(99, score(239, 1, 240, null).level) // 99.6
        assertEquals(1, score(0, 239, 240, null).level) // 0.2
        assertEquals(0, score(0, 240, 240, null).level)
        assertEquals(58, score(23, 17, 40, null).level) // 소수로 곱하면 57.49…가 되는 57.5
    }

    @Test
    fun `모두 같은 값이어도 위치는 보이고 z만 비운다`() {
        val same = List(20) { 0.1 }
        assertScore(position = 0.5, level = 50, score(0.1, same))
        assertScore(position = 1.0, level = 100, score(0.2, same))
        assertNull(score(0.1, same).z)
        assertNull(score(0.2, same).z)
    }

    @Test
    fun `가격은 시세의 거래일보다 앞선 종가와 비교한다`() {
        // 오늘 봉의 종가 1000은 비교 대상에 들어가지 않는다.
        val gauge = gauges(history(days = 60, todayBar = bar(0, "1000", "7")), price = "4").price
        assertScores(listOf(2 / deviation(20), 2 / deviation(40), 2 / deviation(60)), gauge)
    }

    @Test
    fun `날짜가 모자란 기간만 비운다`() {
        val gauges = gauges(history(days = 40), price = "4")
        assertScores(listOf(2 / deviation(20), 2 / deviation(40), null), gauges.price)
        // 마지막 완료일이 비교할 값이므로 비교 대상은 하루 적다.
        assertNotNull(gauges.volume.scores[0])
        assertNull(gauges.volume.scores[1])
    }

    @Test
    fun `120일과 240일도 같은 방법으로 비교하고 모자라면 그 기간만 비운다`() {
        val z = PERIODS.map { 2 / deviation(it) }
        assertScores(z, gauges(history(days = 240), price = "4").price)
        assertScores(z.dropLast(1) + null, gauges(history(days = 239), price = "4").price)
        assertScore(position = 1.0, level = 100, gauges(history(days = 240), price = "4").price.scores.last()!!)
    }

    @Test
    fun `종가가 모두 같으면 z만 비운다`() {
        val bars = (60 downTo 1).map { bar(it, "0.1", "5") }
        val scores = gauges(History(today, false, bars, null), price = "4").price.scores
        assertEquals(listOf(1.0, 1.0, 1.0), scores.take(3).map { it!!.position })
        assertEquals(listOf(null, null, null), scores.take(3).map { it!!.z })
    }

    @Test
    fun `새 거래일의 시세가 먼저 오면 기록을 새로 받을 때까지 가격을 비운다`() {
        val history = history(days = 60)
        val gauge = gauges(history, BigDecimal("4"), today.plusDays(1), today.plusDays(1), hasFlows = true).price
        assertScores(listOf(null, null, null), gauge)
    }

    @Test
    fun `장중 거래량은 마지막 완료일을 비교하고 오늘은 비율만 보인다`() {
        val bars = history(days = 61, lastVolume = "4").bars + bar(0, "2", "1")
        val gauges = gauges(History(today, finished = false, bars, flows = null), price = "2")
        assertScores(listOf(2 / deviation(20), 2 / deviation(40), 2 / deviation(60)), gauges.volume)
        assertEquals(today.minusDays(1), gauges.volume.asOf)
        // 직전 20일은 완료일의 4와 그 앞의 3이 9개, 1이 10개다.
        assertEquals(1 / (41 / 20.0), gauges.volumeRate!!.toDouble(), 1e-9)
    }

    @Test
    fun `장이 끝나면 오늘 거래량을 비교한다`() {
        val gauges = gauges(history(days = 60, todayBar = bar(0, "2", "4"), finished = true), price = "2")
        assertScores(listOf(2 / deviation(20), 2 / deviation(40), 2 / deviation(60)), gauges.volume)
        assertNull(gauges.volume.asOf)
        assertNull(gauges.volumeRate)
    }

    @Test
    fun `오늘 잠정 순매수를 확정된 날과 비교하고 잠정으로 표시한다`() {
        val history = flowHistory(todayFlow = flow(0, "40", "-10", confirmed = false), todayVolume = "10")
        val gauges = gauges(history, price = "2")
        assertScores(listOf(2 / deviation(20), 2 / deviation(40), 2 / deviation(60)), gauges.foreigner!!)
        assertScores(listOf(-3 / deviation(20), -3 / deviation(40), -3 / deviation(60)), gauges.institution!!)
        assertTrue(gauges.foreigner.provisional)
        assertNull(gauges.foreigner.asOf)
    }

    @Test
    fun `오늘 기록이 확정되면 잠정으로 표시하지 않는다`() {
        val history = flowHistory(todayFlow = flow(0, "40", "40", confirmed = true), todayVolume = "10")
        assertFalse(gauges(history, price = "2").foreigner!!.provisional)
    }

    @Test
    fun `오늘 기록이나 거래량이 없으면 마지막 확정일을 쓰고 날짜를 알린다`() {
        val noRecord = flowHistory(todayFlow = null, todayVolume = "10")
        val noVolume = flowHistory(todayFlow = flow(0, "40", "40", confirmed = false), todayVolume = null)
        val zeroVolume = flowHistory(todayFlow = flow(0, "40", "40", confirmed = false), todayVolume = "0")
        for (history in listOf(noRecord, noVolume, zeroVolume)) {
            val gauge = gauges(history, price = "2").foreigner!!
            assertEquals(today.minusDays(1), gauge.asOf)
            assertFalse(gauge.provisional)
            assertNotNull(gauge.scores[0])
            assertNull(gauge.scores[2]) // 확정된 60일 중 하루를 비교할 값으로 썼다.
        }
    }

    @Test
    fun `지난 날의 잠정치는 비교 대상에 넣지 않는다`() {
        val history = flowHistory(todayFlow = flow(0, "40", "40", confirmed = true), todayVolume = "10")
        val flows = history.flows!!.map { if (it.day == day(1)) flow(1, "9999", "9999", confirmed = false) else it }
        val gauge = gauges(History(today, false, history.bars, flows), price = "2").foreigner!!
        assertEquals(2.0, gauge.scores[0]!!.z!!, 0.1)
        assertNull(gauge.scores[2])
    }

    @Test
    fun `순매수 비율은 계기판이 비교한 값이고 날짜가 모자라도 보인다`() {
        val provisional = gauges(
            flowHistory(todayFlow = flow(0, "4", "-1", confirmed = false), todayVolume = "10"),
            price = "2",
        )
        assertEquals(0.4, provisional.foreigner!!.netShare!!, 1e-12)
        assertEquals(-0.1, provisional.institution!!.netShare!!, 1e-12)
        assertTrue(provisional.foreigner!!.provisional)

        // 오늘 기록이 없으면 제목의 날짜와 같은 마지막 확정일의 비율이다.
        val yesterday = gauges(flowHistory(todayFlow = null, todayVolume = "10"), price = "2").foreigner!!
        assertEquals(3.0, yesterday.netShare!!, 1e-12)
        assertEquals(today.minusDays(1), yesterday.asOf)

        val short = gauges(History(today, true, emptyList(), listOf(flow(0, "4", "-1", confirmed = true))), price = "2")
        assertEquals(PERIODS.map { null }, short.foreigner!!.scores)
        assertEquals(0.4, short.foreigner!!.netShare!!, 1e-12)

        val none = gauges(History(today, true, emptyList(), emptyList()), price = "2")
        assertNull(none.foreigner!!.netShare)
        assertNull(none.volume.netShare)
    }

    @Test
    fun `미국 종목은 외국인과 기관 열이 없다`() {
        val gauges = gauges(history(days = 60), price = "2")
        assertNull(gauges.foreigner)
        assertNull(gauges.institution)
        assertNull(gauges(null, null, null, today, hasFlows = false).foreigner)
        assertScores(listOf(null, null, null), gauges(null, null, null, today, hasFlows = true).foreigner!!)
    }

    @Test
    fun `거래일이 바뀌었는데 기록을 못 받았으면 값의 날짜를 알린다`() {
        val tomorrow = today.plusDays(1)
        val finished = history(days = 60, todayBar = bar(0, "2", "4"), finished = true)
        assertEquals(today, gauges(finished, price = "2", now = tomorrow).volume.asOf)

        val confirmed = flowHistory(todayFlow = flow(0, "40", "40", confirmed = true), todayVolume = "10")
        val stale = gauges(confirmed, price = "2", now = tomorrow)
        assertEquals(today, stale.foreigner!!.asOf)
        assertEquals(today, stale.institution!!.asOf)
        assertNull(stale.volumeRate) // 어제의 거래량이므로 오늘 비율로 보이지 않는다.
        assertNotNull(gauges(confirmed, price = "2").volumeRate)
    }

    @Test
    fun `거래일이 바뀌면 전날 잠정치 대신 마지막 확정일을 쓴다`() {
        val history = flowHistory(todayFlow = flow(0, "9999", "9999", confirmed = false), todayVolume = "10")
        assertTrue(gauges(history, price = "2").foreigner!!.provisional)
        for (now in listOf(today.plusDays(1), null)) {
            val gauge = gauges(history, price = "2", now = now).foreigner!!
            assertFalse(gauge.provisional)
            assertEquals(today.minusDays(1), gauge.asOf)
            assertEquals(1.0, gauge.scores[0]!!.z!!, 0.1)
        }
    }

    @Test
    fun `확정된 날은 같은 기록의 거래량으로, 오늘 잠정치는 일봉 거래량으로 나눈다`() {
        // 액면분할로 지난 일봉 거래량만 50배가 되어도 비율은 그대로다.
        val history = flowHistory(todayFlow = flow(0, "40", "-10", confirmed = false), todayVolume = "10")
        val split = history.bars.map { if (it.key == day(0)) it else it.copy(volume = it.volume!! * BigDecimal(50)) }
        val gauges = gauges(History(today, false, split, history.flows), price = "2")
        assertScores(listOf(2 / deviation(20), 2 / deviation(40), 2 / deviation(60)), gauges.foreigner!!)
        assertScores(listOf(-3 / deviation(20), -3 / deviation(40), -3 / deviation(60)), gauges.institution!!)
    }

    private fun gauges(history: History, price: String, now: LocalDate? = today) =
        gauges(history, BigDecimal(price), today, now, history.flows != null)

    private fun day(ago: Int) = today.minusDays(ago.toLong()).toEpochDay()

    private fun bar(ago: Int, close: String, volume: String?): Bar {
        val price = BigDecimal(close)
        return Bar(day(ago), price, price, price, price, volume?.let(::BigDecimal))
    }

    private fun flow(ago: Int, foreigner: String, institution: String, confirmed: Boolean) =
        InvestorFlow(day(ago), BigDecimal(foreigner), BigDecimal(institution), confirmed, BigDecimal(10).takeIf { confirmed })

    private fun oneOrThree(ago: Int) = if (ago % 2 == 0) "1" else "3"

    /** 종가와 거래량이 1과 3을 번갈아 가는 지난 [days]일. */
    private fun history(days: Int, todayBar: Bar? = null, finished: Boolean = false, lastVolume: String? = null) = History(
        today,
        finished,
        (days downTo 1).map { bar(it, oneOrThree(it), lastVolume.takeIf { _ -> it == 1 } ?: oneOrThree(it)) } +
            listOfNotNull(todayBar),
        flows = null,
    )

    /** 지난 60일의 거래량은 10이고 순매수 비율은 1과 3을 번갈아 간다. */
    private fun flowHistory(todayFlow: InvestorFlow?, todayVolume: String?) = History(
        today,
        finished = false,
        (60 downTo 1).map { bar(it, "2", "10") } + bar(0, "2", todayVolume),
        (60 downTo 1).map { flow(it, "${oneOrThree(it)}0", "${oneOrThree(it)}0", confirmed = true) } + listOfNotNull(todayFlow),
    )

    private fun assertScore(position: Double, level: Int, actual: Score) {
        assertEquals(position, actual.position, 1e-12)
        assertEquals(level, actual.level)
    }

    /** 짧은 기간부터 z를 비교한다. null은 날짜가 모자란 기간이고, [expected]에 없는 긴 기간도 비어야 한다. */
    private fun assertScores(expected: List<Double?>, gauge: Gauge) {
        assertEquals(PERIODS.size, gauge.scores.size)
        gauge.scores.drop(expected.size).forEach(::assertNull)
        expected.zip(gauge.scores).forEach { (want, got) ->
            if (want == null) assertNull(got) else assertEquals(want, got!!.z!!, 1e-9)
        }
    }
}
