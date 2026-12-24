package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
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
        val gauge = gauges(history(days = 60, todayBar = bar(0, "1000", "7")), price = "4")[Measure.PRICE]
        assertScores(listOf(2 / deviation(20), 2 / deviation(40), 2 / deviation(60)), gauge)
    }

    @Test
    fun `날짜가 모자란 기간만 비운다`() {
        val gauges = gauges(history(days = 40), price = "4")
        assertScores(listOf(2 / deviation(20), 2 / deviation(40), null), gauges[Measure.PRICE])
        // 마지막 완료일이 비교할 값이므로 비교 대상은 하루 적다.
        assertNotNull(gauges[Measure.VOLUME].scores[0])
        assertNull(gauges[Measure.VOLUME].scores[1])
    }

    @Test
    fun `120일과 240일도 같은 방법으로 비교하고 모자라면 그 기간만 비운다`() {
        val z = PERIODS.map { 2 / deviation(it) }
        assertScores(z, gauges(history(days = 240), price = "4")[Measure.PRICE])
        assertScores(z.dropLast(1) + null, gauges(history(days = 239), price = "4")[Measure.PRICE])
        assertScore(position = 1.0, level = 100, gauges(history(days = 240), price = "4")[Measure.PRICE].scores.last()!!)
    }

    @Test
    fun `종가가 모두 같으면 z만 비운다`() {
        val bars = (60 downTo 1).map { bar(it, "0.1", "5") }
        val scores = gauges(history(bars), price = "4")[Measure.PRICE].scores
        assertEquals(listOf(1.0, 1.0, 1.0), scores.take(3).map { it!!.position })
        assertEquals(listOf(null, null, null), scores.take(3).map { it!!.z })
    }

    @Test
    fun `새 거래일의 시세가 먼저 오면 기록을 새로 받을 때까지 가격을 비운다`() {
        val history = history(days = 60)
        val gauge = gauges(history, BigDecimal("4"), today.plusDays(1), today.plusDays(1), Measure.entries, sums = false)[Measure.PRICE]
        assertScores(listOf(null, null, null), gauge)
    }

    @Test
    fun `장중 거래량은 마지막 완료일을 비교하고 오늘은 비율만 보인다`() {
        val bars = history(days = 61, lastVolume = "4").barList + bar(0, "2", "1")
        val gauges = gauges(history(bars), price = "2")
        assertScores(listOf(2 / deviation(20), 2 / deviation(40), 2 / deviation(60)), gauges[Measure.VOLUME])
        assertEquals(today.minusDays(1), gauges[Measure.VOLUME].asOf)
        // 직전 20일은 완료일의 4와 그 앞의 3이 9개, 1이 10개다.
        assertEquals(1 / (41 / 20.0), gauges.volumeRate!!.toDouble(), 1e-9)
    }

    @Test
    fun `장이 끝나면 오늘 거래량을 비교한다`() {
        val gauges = gauges(history(days = 60, todayBar = bar(0, "2", "4"), finished = true), price = "2")
        assertScores(listOf(2 / deviation(20), 2 / deviation(40), 2 / deviation(60)), gauges[Measure.VOLUME])
        assertNull(gauges[Measure.VOLUME].asOf)
        assertNull(gauges.volumeRate)
    }

    @Test
    fun `오늘 잠정 순매수를 확정된 날과 비교하고 잠정으로 표시한다`() {
        val history = flowHistory(todayFlow = flow(0, "40", "-10", confirmed = false), todayVolume = "10")
        val gauges = gauges(history, price = "2")
        assertScores(listOf(2 / deviation(20), 2 / deviation(40), 2 / deviation(60)), gauges[Measure.FOREIGNER])
        assertScores(listOf(-3 / deviation(20), -3 / deviation(40), -3 / deviation(60)), gauges[Measure.INSTITUTION])
        assertEquals(Partial.PROVISIONAL, gauges[Measure.FOREIGNER].partial)
        assertNull(gauges[Measure.FOREIGNER].asOf)
    }

    @Test
    fun `오늘 기록이 확정되면 잠정으로 표시하지 않는다`() {
        val history = flowHistory(todayFlow = flow(0, "40", "40", confirmed = true), todayVolume = "10")
        assertNull(gauges(history, price = "2")[Measure.FOREIGNER].partial)
    }

    @Test
    fun `오늘 기록이나 거래량이 없으면 마지막 확정일을 쓰고 날짜를 알린다`() {
        val noRecord = flowHistory(todayFlow = null, todayVolume = "10")
        val noVolume = flowHistory(todayFlow = flow(0, "40", "40", confirmed = false), todayVolume = null)
        val zeroVolume = flowHistory(todayFlow = flow(0, "40", "40", confirmed = false), todayVolume = "0")
        for (history in listOf(noRecord, noVolume, zeroVolume)) {
            val gauge = gauges(history, price = "2")[Measure.FOREIGNER]
            assertEquals(today.minusDays(1), gauge.asOf)
            assertNull(gauge.partial)
            assertNotNull(gauge.scores[0])
            assertNull(gauge.scores[2]) // 확정된 60일 중 하루를 비교할 값으로 썼다.
        }
    }

    @Test
    fun `지난 날의 잠정치는 비교 대상에 넣지 않는다`() {
        val history = flowHistory(todayFlow = flow(0, "40", "40", confirmed = true), todayVolume = "10")
        val flows = history.investors.map { if (it.key == day(1)) flow(1, "9999", "9999", confirmed = false) else it }
        val gauge = gauges(history(history.barList, investors = flows), price = "2")[Measure.FOREIGNER]
        assertEquals(2.0, gauge.scores[0]!!.z!!, 0.1)
        assertNull(gauge.scores[2])
    }

    @Test
    fun `순매수 비율은 계기판이 비교한 값이고 날짜가 모자라도 보인다`() {
        val provisional = gauges(
            flowHistory(todayFlow = flow(0, "4", "-1", confirmed = false), todayVolume = "10"),
            price = "2",
        )
        assertEquals(0.4, provisional[Measure.FOREIGNER].value!!, 1e-12)
        assertEquals(-0.1, provisional[Measure.INSTITUTION].value!!, 1e-12)
        assertEquals(Partial.PROVISIONAL, provisional[Measure.FOREIGNER].partial)

        // 오늘 기록이 없으면 제목의 날짜와 같은 마지막 확정일의 비율이다.
        val yesterday = gauges(flowHistory(todayFlow = null, todayVolume = "10"), price = "2")[Measure.FOREIGNER]
        assertEquals(3.0, yesterday.value!!, 1e-12)
        assertEquals(today.minusDays(1), yesterday.asOf)

        val short = gauges(history(emptyList(), true, listOf(flow(0, "4", "-1", confirmed = true))), price = "2")
        assertEquals(PERIODS.map { null }, short[Measure.FOREIGNER].scores)
        assertEquals(0.4, short[Measure.FOREIGNER].value!!, 1e-12)

        val none = gauges(history(emptyList(), true), price = "2")
        assertNull(none[Measure.FOREIGNER].value)
        assertNull(none[Measure.VOLUME].value)
    }

    @Test
    fun `청한 항목만 열을 만들고 받기 전에는 비워 둔다`() {
        val common = Measure.entries.filter { it.covers(Country.US) }
        val empty = gauges(History(), BigDecimal("2"), today, today, common, sums = false)
        assertEquals(common, empty.columns.keys.toList())
        for (gauge in empty.columns.values) {
            assertScores(listOf(null, null, null), gauge)
            assertNull(gauge.value)
        }
    }

    @Test
    fun `등락률은 전 거래일 종가와 비교하고 현재가를 따라 움직인다`() {
        // 종가가 1과 3을 번갈아 가므로 하루 등락률은 +200%와 -66.7%다. 어제 종가는 3이다.
        val history = history(days = 61, todayBar = bar(0, "1000", "7"))
        val changes = List(20) { if (it % 2 == 0) 2.0 else -2 / 3.0 }
        val up = gauges(history, price = "12")[Measure.CHANGE]
        assertEquals(3.0, up.value!!, 1e-12)
        assertEquals(100, up.scores[0]!!.level)
        assertEquals(score(3.0, changes).z!!, up.scores[0]!!.z!!, 1e-9)
        val down = gauges(history, price = "0.3")[Measure.CHANGE]
        assertEquals(-0.9, down.value!!, 1e-12)
        assertEquals(0, down.scores[0]!!.level)
        // 60일의 등락률에는 종가가 61개 필요하다.
        assertNotNull(up.scores[2])
        assertNull(gauges(history(days = 60), price = "12")[Measure.CHANGE].scores[2])
        assertNull(gauges(history, BigDecimal("12"), today.plusDays(1), today.plusDays(1), Measure.entries, sums = false)[Measure.CHANGE].value)
    }

    @Test
    fun `새 거래일에 시세가 아직 전 거래일 것이면 가격과 등락률에 그 날짜를 붙인다`() {
        // 기록은 새 거래일 것이고 어제 종가는 3, 그저께 종가는 1이다.
        val history = history(days = 62)
        for (measure in listOf(Measure.PRICE, Measure.CHANGE)) {
            val yesterday = gauges(history, BigDecimal("3"), today.minusDays(1), today, Measure.entries, sums = false)[measure]
            assertEquals(today.minusDays(1), yesterday.asOf)
            assertNotNull(yesterday.scores[2])
            assertNull(gauges(history, price = "3")[measure].asOf)
        }
        val change = gauges(history, BigDecimal("3"), today.minusDays(1), today, Measure.entries, sums = false)[Measure.CHANGE]
        assertEquals(2.0, change.value!!, 1e-12)
    }

    @Test
    fun `변동폭은 전 거래일 종가로 나누고 장중에는 오늘 값에 장중을 붙인다`() {
        fun swing(ago: Int, high: String) =
            Bar(day(ago), BigDecimal(10), BigDecimal(high), BigDecimal(9), BigDecimal(10), BigDecimal(1))
        val past = (30 downTo 1).map { swing(it, "11") }
        val open = gauges(history(past + swing(0, "14")), price = "10")[Measure.RANGE]
        assertEquals(0.5, open.value!!, 1e-12)
        assertEquals(Partial.INTRADAY, open.partial)
        assertNull(open.asOf)
        assertEquals(100, open.scores[0]!!.level)

        val closed = gauges(history(past + swing(0, "14"), finished = true), price = "10")[Measure.RANGE]
        assertEquals(0.5, closed.value!!, 1e-12)
        assertNull(closed.partial)

        val noBar = gauges(history(past), price = "10")[Measure.RANGE]
        assertEquals(0.2, noBar.value!!, 1e-12)
        assertEquals(today.minusDays(1), noBar.asOf)
        assertNull(noBar.partial)

        // 거래일이 바뀐 뒤에 남은 어제의 덜 끝난 값은 쓰지 않는다.
        val stale = gauges(history(past + swing(0, "14")), price = "10", now = today.plusDays(1))[Measure.RANGE]
        assertEquals(today.minusDays(1), stale.asOf)
    }

    @Test
    fun `개인과 연기금은 확정된 날만, 보유율은 나온 날만 쓴다`() {
        fun investors(ago: Int, individual: String?, pension: String?, holding: String?) = TrendDay(
            day(ago),
            mapOf(
                Measure.INDIVIDUAL to individual?.let(::BigDecimal),
                Measure.FOREIGNER to BigDecimal.ONE,
                Measure.PENSION to pension?.let(::BigDecimal),
                Measure.FOREIGN_HOLDING to holding?.let(::BigDecimal),
            ),
            BigDecimal(10).takeIf { individual != null },
            confirmed = individual != null,
        )
        val days = (22 downTo 2).map { investors(it, "1", "0", "0.5") } +
            investors(1, "-4", "2", "0.4") + investors(0, null, null, null)
        val gauges = gauges(history(listOf(bar(0, "2", "10")), investors = days), price = "2")
        val expected = mapOf(Measure.INDIVIDUAL to -0.4, Measure.PENSION to 0.2, Measure.FOREIGN_HOLDING to 0.4)
        for ((measure, value) in expected) {
            assertEquals(value, gauges[measure].value!!, 1e-12)
            assertEquals(today.minusDays(1), gauges[measure].asOf)
            assertNull(gauges[measure].partial)
        }
        assertEquals(listOf(0, 100, 0), expected.keys.map { gauges[it].scores[0]!!.level })
        assertEquals(Partial.PROVISIONAL, gauges[Measure.FOREIGNER].partial)
    }

    @Test
    fun `프로그램은 투자자별 기록의 거래량으로, 확정 전의 오늘은 일봉 거래량으로 나눈다`() {
        val investors = (21 downTo 1).filter { it != 5 }.map { flow(it, "1", "1", confirmed = true) }
        fun program(todayConfirmed: Boolean) = mapOf(
            Source.PROGRAM to (21 downTo 0).map {
                TrendDay(day(it), mapOf(Measure.PROGRAM to BigDecimal(if (it == 0) 6 else 1)), confirmed = it > 0 || todayConfirmed)
            },
        )
        val bars = listOf(bar(0, "2", "20"))
        val open = gauges(history(bars, investors = investors, trends = program(false)), price = "2")[Measure.PROGRAM]
        assertEquals(0.3, open.value!!, 1e-12)
        assertEquals(Partial.PROVISIONAL, open.partial)
        assertEquals(100, open.scores[0]!!.level) // 거래량을 모르는 닷새 전을 빼도 20일이 남는다.
        assertNull(open.scores[1])

        val closed = gauges(history(bars, true, investors, program(true)), price = "2")[Measure.PROGRAM]
        assertEquals(0.3, closed.value!!, 1e-12)
        assertNull(closed.partial)

        val tomorrow = gauges(history(bars, investors = investors, trends = program(false)), price = "2", now = today.plusDays(1))
        assertEquals(today.minusDays(1), tomorrow[Measure.PROGRAM].asOf)
        assertEquals(0.1, tomorrow[Measure.PROGRAM].value!!, 1e-12)
    }

    @Test
    fun `공매도와 신용잔고는 비어 있는 날을 0으로 보지 않고 뺀다`() {
        fun days(measure: Measure) = (25 downTo 0).filter { it != 7 }.map {
            TrendDay(day(it), mapOf(measure to when (it) {
                0, 3 -> null
                1 -> BigDecimal("0.01")
                else -> BigDecimal("0.02")
            }))
        }
        val trends = mapOf(Source.SHORT_SELLING to days(Measure.SHORT_SELLING), Source.CREDIT to days(Measure.CREDIT))
        val gauges = gauges(history(emptyList(), trends = trends), price = "2")
        for (measure in listOf(Measure.SHORT_SELLING, Measure.CREDIT)) {
            assertEquals(0.01, gauges[measure].value!!, 1e-12)
            assertEquals(today.minusDays(1), gauges[measure].asOf)
            assertEquals(0, gauges[measure].scores[0]!!.level) // 0으로 셌다면 가장 낮지 않다.
        }
    }

    @Test
    fun `거래일이 바뀌었는데 기록을 못 받았으면 값의 날짜를 알린다`() {
        val tomorrow = today.plusDays(1)
        val finished = history(days = 60, todayBar = bar(0, "2", "4"), finished = true)
        assertEquals(today, gauges(finished, price = "2", now = tomorrow)[Measure.VOLUME].asOf)

        val confirmed = flowHistory(todayFlow = flow(0, "40", "40", confirmed = true), todayVolume = "10")
        val stale = gauges(confirmed, price = "2", now = tomorrow)
        assertEquals(today, stale[Measure.FOREIGNER].asOf)
        assertEquals(today, stale[Measure.INSTITUTION].asOf)
        assertNull(stale.volumeRate) // 어제의 거래량이므로 오늘 비율로 보이지 않는다.
        assertNotNull(gauges(confirmed, price = "2").volumeRate)
    }

    @Test
    fun `거래일이 바뀌면 전날 잠정치 대신 마지막 확정일을 쓴다`() {
        val history = flowHistory(todayFlow = flow(0, "9999", "9999", confirmed = false), todayVolume = "10")
        assertEquals(Partial.PROVISIONAL, gauges(history, price = "2")[Measure.FOREIGNER].partial)
        for (now in listOf(today.plusDays(1), null)) {
            val gauge = gauges(history, price = "2", now = now)[Measure.FOREIGNER]
            assertNull(gauge.partial)
            assertEquals(today.minusDays(1), gauge.asOf)
            assertEquals(1.0, gauge.scores[0]!!.z!!, 0.1)
        }
    }

    @Test
    fun `확정된 날은 같은 기록의 거래량으로, 오늘 잠정치는 일봉 거래량으로 나눈다`() {
        // 액면분할로 지난 일봉 거래량만 50배가 되어도 비율은 그대로다.
        val history = flowHistory(todayFlow = flow(0, "40", "-10", confirmed = false), todayVolume = "10")
        val split = history.barList.map { if (it.key == day(0)) it else it.copy(volume = it.volume!! * BigDecimal(50)) }
        val gauges = gauges(history(split, investors = history.investors), price = "2")
        assertScores(listOf(2 / deviation(20), 2 / deviation(40), 2 / deviation(60)), gauges[Measure.FOREIGNER])
        assertScores(listOf(-3 / deviation(20), -3 / deviation(40), -3 / deviation(60)), gauges[Measure.INSTITUTION])
    }

    @Test
    fun `기간마다 마지막 확정일까지의 순매수를 더하고 오늘 잠정치는 넣지 않는다`() {
        val open = sumHistory(120) + net(0, "9999", confirmed = false)
        // 1일 전부터 n일 전까지의 합
        assertSums(listOf(210, 820, 1830, 7260, null), open)
        assertSums(listOf(210, 820, 1830, 7260, null), sumHistory(120))
    }

    @Test
    fun `오늘이 확정되면 오늘을 넣고 가장 오래된 날을 뺀다`() {
        assertSums(listOf(190 + 1000, 780 + 1000, 1770 + 1000), sumHistory(60) + net(0, "1000"))
    }

    @Test
    fun `빠진 날이 있으면 더 오래된 날로 채우지 않고 비운다`() {
        val all = sumHistory(120)
        assertSums(listOf(210, null, null, null, null), all.filter { it.key != day(30) })
        assertSums(listOf(210, null, null, null, null), all.map { if (it.key == day(30)) net(30, null) else it })
        assertSums(listOf(210, null, null, null, null), all.map { if (it.key == day(30)) net(30, "30", confirmed = false) else it })
    }

    @Test
    fun `마지막 날이 늦게 나오면 그 전 확정일까지 더한다`() {
        assertSums(listOf(230, 860, null), sumHistory(60).filter { it.key != day(1) })
    }

    @Test
    fun `거래가 없던 날은 기록이 없어도 0주로 센다`() {
        val idle = setOf(day(1), day(5))
        val bars = sumBars(60).map { if (it.key in idle) it.copy(volume = BigDecimal.ZERO) else it }
        assertSums(listOf(204, 814, 1824), sumHistory(60).filter { it.key !in idle }, bars)
    }

    @Test
    fun `거래일 수가 모자라거나 일봉을 받지 못했으면 비운다`() {
        assertSums(listOf(210, null, null), sumHistory(39))
        assertSums(listOf(210, null, null), sumHistory(60), sumBars(39))
        assertSums(listOf(null, null, null), sumHistory(60), emptyList())
    }

    @Test
    fun `액면분할이나 병합 전의 날이 끼면 비운다`() {
        for (factor in listOf("5", "2", "0.5", "0.1")) {
            fun splitBefore(ago: Int) = sumBars(60).map { if (it.key < day(ago)) it.copy(volume = it.volume!! * BigDecimal(factor)) else it }
            assertSums(listOf(210, null, null), sumHistory(60), splitBefore(20))
            assertSums(listOf(null, null, null), sumHistory(60), splitBefore(19))
        }
        // 오늘 분할했으면 확정된 날은 모두 옛 단위다.
        assertSums(listOf(null, null, null), sumHistory(60), sumBars(60).map { if (it.key < day(0)) it.copy(volume = BigDecimal(5000)) else it })
        // 두 기록의 거래량이 조금 다른 것은 분할이 아니다.
        assertSums(listOf(210, 820, 1830), sumHistory(60), sumBars(60).map { it.copy(volume = BigDecimal(1205)) })
    }

    @Test
    fun `합계는 순매수 항목에만 있고 끄면 구하지 않는다`() {
        val history = history(sumBars(60), investors = sumHistory(60))
        val none = PERIODS.map { null }
        val on = gauges(history, price = "2").columns
        assertEquals(setOf(Measure.FOREIGNER), on.filterValues { it.sums != none }.keys)
        val off = gauges(history, BigDecimal("2"), today, today, Measure.entries, sums = false).columns
        assertTrue(off.values.all { it.sums == none })
        assertEquals(on.getValue(Measure.FOREIGNER).scores.map { it?.z }, off.getValue(Measure.FOREIGNER).scores.map { it?.z })
    }

    /** n일 전에는 n주를 순매수했고 거래량은 늘 1000주다. */
    private fun sumHistory(days: Int) = (days downTo 1).map { net(it, "$it") }

    private fun net(ago: Int, foreigner: String?, confirmed: Boolean = true) =
        TrendDay(day(ago), mapOf(Measure.FOREIGNER to foreigner?.let(::BigDecimal)), BigDecimal(1000).takeIf { confirmed }, confirmed)

    /** 오늘은 아직 거래량이 덜 쌓였다. */
    private fun sumBars(days: Int) = (days downTo 1).map { bar(it, "2", "1000") } + bar(0, "2", "10")

    private fun assertSums(expected: List<Int?>, days: List<TrendDay>, bars: List<Bar> = sumBars(120)) {
        val sums = gauges(history(bars, investors = days), price = "2")[Measure.FOREIGNER].sums
        assertEquals(expected + List(PERIODS.size - expected.size) { null }, sums.map { it?.toInt() })
    }

    private fun gauges(history: History, price: String, now: LocalDate? = today) =
        gauges(history, BigDecimal(price), today, now, Measure.entries, sums = true)

    private operator fun Gauges.get(measure: Measure) = columns.getValue(measure)

    private fun history(
        bars: List<Bar>,
        finished: Boolean = false,
        investors: List<TrendDay> = emptyList(),
        trends: Map<Source, List<TrendDay>> = emptyMap(),
    ) = History(
        Feed(Daily(today, finished, bars), fresh = true),
        (trends + (Source.INVESTORS to investors)).mapValues { Feed(Daily(today, finished, it.value), fresh = true) },
    )

    private val History.barList get() = bars.value!!.items
    private val History.investors get() = trends.getValue(Source.INVESTORS).value!!.items

    private fun day(ago: Int) = today.minusDays(ago.toLong()).toEpochDay()

    private fun bar(ago: Int, close: String, volume: String?): Bar {
        val price = BigDecimal(close)
        return Bar(day(ago), price, price, price, price, volume?.let(::BigDecimal))
    }

    private fun flow(ago: Int, foreigner: String, institution: String, confirmed: Boolean) =
        TrendDay(
            day(ago),
            mapOf(Measure.FOREIGNER to BigDecimal(foreigner), Measure.INSTITUTION to BigDecimal(institution)),
            BigDecimal(10).takeIf { confirmed },
            confirmed,
        )

    private fun oneOrThree(ago: Int) = if (ago % 2 == 0) "1" else "3"

    /** 종가와 거래량이 1과 3을 번갈아 가는 지난 [days]일. */
    private fun history(days: Int, todayBar: Bar? = null, finished: Boolean = false, lastVolume: String? = null) = history(
        (days downTo 1).map { bar(it, oneOrThree(it), lastVolume.takeIf { _ -> it == 1 } ?: oneOrThree(it)) } +
            listOfNotNull(todayBar),
        finished,
    )

    /** 지난 60일의 거래량은 10이고 순매수 비율은 1과 3을 번갈아 간다. */
    private fun flowHistory(todayFlow: TrendDay?, todayVolume: String?) = history(
        (60 downTo 1).map { bar(it, "2", "10") } + bar(0, "2", todayVolume),
        investors = (60 downTo 1).map { flow(it, "${oneOrThree(it)}0", "${oneOrThree(it)}0", confirmed = true) } + listOfNotNull(todayFlow),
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
