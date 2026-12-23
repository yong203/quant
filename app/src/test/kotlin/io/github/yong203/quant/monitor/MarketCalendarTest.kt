package io.github.yong203.quant.monitor

import io.github.yong203.quant.candle
import io.github.yong203.quant.candlePage
import io.github.yong203.quant.toss.CalendarPage
import io.github.yong203.quant.toss.CandlePage
import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.KrDay
import io.github.yong203.quant.toss.UsDay
import io.github.yong203.quant.toss.tossJson
import java.math.BigDecimal
import java.time.LocalDate
import java.time.OffsetDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarketCalendarTest {
    private val kr: MarketCalendar = krCalendar(krDay("2026-03-24"), krDay("2026-03-25"), krDay("2026-03-26"))
    private val krHoliday: MarketCalendar = krCalendar(krDay("2026-05-04"), """{"date":"2026-05-05","integrated":null}""", krDay("2026-05-06"))
    private val us: MarketCalendar = usCalendar(usDay("2026-03-24", "2026-03-25"), usDay("2026-03-25", "2026-03-26"), usDay("2026-03-26", "2026-03-27"))

    @Test
    fun `국내 시세는 장이 열리기 전까지 전 영업일에 속한다`() {
        assertEquals("2026-03-24", kr.day("2026-03-25T07:59:59+09:00"))
        assertEquals("2026-03-25", kr.day("2026-03-25T08:00:00+09:00"))
        assertEquals("2026-03-25", kr.day("2026-03-25T23:00:00+09:00"))
    }

    @Test
    fun `휴장일의 시세는 전 영업일에 속한다`() {
        assertEquals("2026-05-04", krHoliday.day("2026-05-05T11:00:00+09:00"))
    }

    @Test
    fun `미국 시세는 데이마켓이 시작할 때 다음 거래일로 넘어간다`() {
        assertEquals("2026-03-24", us.day("2026-03-25T06:59:00+09:00"))
        assertEquals("2026-03-25", us.day("2026-03-25T09:00:00+09:00"))
        assertEquals("2026-03-25", us.day("2026-03-26T04:00:00+09:00"))
    }

    @Test
    fun `달력보다 오래된 시세는 현지 날짜로 정한다`() {
        assertEquals("2026-03-10", kr.day("2026-03-10T15:30:00+09:00"))
        assertEquals("2026-03-10", us.day("2026-03-10T15:30:00-04:00"))
        assertEquals("2026-03-11", us.day("2026-03-10T20:30:00-04:00"))
    }

    @Test
    fun `거래일의 마지막 장이 끝나야 하루가 끝난다`() {
        val day = LocalDate.parse("2026-03-25")
        fun MarketCalendar.finished(at: String) = isFinished(day, OffsetDateTime.parse(at).toInstant())
        assertEquals(false, kr.finished("2026-03-25T15:30:00+09:00"))
        assertEquals(false, kr.finished("2026-03-25T19:59:59+09:00"))
        assertEquals(true, kr.finished("2026-03-25T20:00:00+09:00"))
        assertEquals(false, us.finished("2026-03-26T06:59:59+09:00"))
        assertEquals(true, us.finished("2026-03-26T07:00:00+09:00"))
    }

    @Test
    fun `장 상태를 알린다`() {
        assertEquals("프리마켓", kr.at("2026-03-25T08:30:00+09:00"))
        assertEquals("정규장", kr.at("2026-03-25T09:00:00+09:00"))
        assertEquals("애프터마켓", kr.at("2026-03-25T15:30:00+09:00"))
        assertEquals("거래 시간 외", kr.at("2026-03-25T20:00:00+09:00"))
        assertEquals("휴장", krHoliday.at("2026-05-05T11:00:00+09:00"))
        assertEquals("데이마켓", us.at("2026-03-25T10:00:00+09:00"))
        assertEquals("정규장", us.at("2026-03-26T01:00:00+09:00"))
    }

    @Test
    fun `정규장과 그 밖의 거래 시간과 닫힌 시간을 구분한다`() {
        val phases = mapOf(
            kr.now("2026-03-25T08:30:00+09:00") to MarketPhase.EXTENDED,
            kr.now("2026-03-25T09:00:00+09:00") to MarketPhase.REGULAR,
            kr.now("2026-03-25T15:30:00+09:00") to MarketPhase.EXTENDED,
            kr.now("2026-03-25T20:00:00+09:00") to MarketPhase.CLOSED,
            krHoliday.now("2026-05-05T11:00:00+09:00") to MarketPhase.CLOSED,
            us.now("2026-03-25T10:00:00+09:00") to MarketPhase.EXTENDED,
            us.now("2026-03-26T01:00:00+09:00") to MarketPhase.REGULAR,
        )
        for ((status, phase) in phases) assertEquals(status?.name, phase, status?.phase)
    }

    @Test
    fun `지금을 덮지 못하는 달력으로는 장 상태를 말하지 않는다`() {
        assertEquals("정규장", kr.at("2026-03-26T10:00:00+09:00"))
        assertNull(kr.at("2026-03-27T10:00:00+09:00"))
        assertNull(us.at("2026-03-27T10:00:00+09:00"))
        assertNull(kr.at("2026-03-23T10:00:00+09:00"))
    }

    @Test
    fun `거래일의 봉이 있든 없든 그 전 봉의 종가를 쓴다`() {
        val withToday = candles("2026-03-25T00:00:00+09:00" to "72000", "2026-03-24T00:00:00+09:00" to "71600")
        val withoutToday = candles("2026-03-24T00:00:00+09:00" to "71600", "2026-03-23T00:00:00+09:00" to "71000")
        val day = LocalDate.parse("2026-03-25")
        assertEquals(BigDecimal("71600"), previousClose(withToday, Country.KR, day))
        assertEquals(BigDecimal("71600"), previousClose(withoutToday, Country.KR, day))
        assertNull(previousClose(withToday.take(1), Country.KR, day))
    }

    @Test
    fun `미국 일봉의 자정이 어떤 오프셋으로 적혀도 거래일을 맞게 읽는다`() {
        val day = LocalDate.parse("2026-03-25")
        for (midnight in listOf("2026-03-%sT00:00:00-04:00", "2026-03-%sT13:00:00+09:00", "2026-03-%sT04:00:00Z")) {
            val candles = candles(midnight.format("25") to "200", midnight.format("24") to "100")
            assertEquals(midnight, BigDecimal("100"), previousClose(candles, Country.US, day))
        }
    }

    @Test
    fun `지수 일봉처럼 장 시작 시각으로 적혀도 거래일을 맞게 읽는다`() {
        val candles = candles("2026-03-25T09:00:00+09:00" to "2812", "2026-03-24T09:00:00+09:00" to "2798")
        assertEquals(BigDecimal("2798"), previousClose(candles, Country.KR, LocalDate.parse("2026-03-25")))
    }

    @Test
    fun `등락률을 소수 비율로 계산한다`() {
        assertEquals(0, BigDecimal("-0.02").compareTo(changeRate(BigDecimal("98"), BigDecimal("100"))))
        assertNull(changeRate(BigDecimal.ONE, BigDecimal.ZERO))
    }

    private fun MarketCalendar.day(at: String) = tradingDay(OffsetDateTime.parse(at).toInstant()).toString()
    private fun MarketCalendar.now(at: String) = status(OffsetDateTime.parse(at).toInstant())
    private fun MarketCalendar.at(at: String) = now(at)?.name

    private fun candles(vararg bars: Pair<String, String>) = tossJson.decodeFromString<CandlePage>(
        candlePage(bars.map { (time, close) -> candle(time, close) }),
    ).candles

    private fun krCalendar(previous: String, today: String, next: String) =
        MarketCalendar.kr(tossJson.decodeFromString<CalendarPage<KrDay>>(page(previous, today, next)))

    private fun usCalendar(previous: String, today: String, next: String) =
        MarketCalendar.us(tossJson.decodeFromString<CalendarPage<UsDay>>(page(previous, today, next)))

    companion object {
        fun page(previous: String, today: String, next: String) =
            """{"today":$today,"previousBusinessDay":$previous,"nextBusinessDay":$next}"""

        fun krDay(date: String) =
            """{"date":"$date","integrated":{
                "preMarket":${session("${date}T08:00", "${date}T09:00")},
                "regularMarket":${session("${date}T09:00", "${date}T15:30")},
                "afterMarket":${session("${date}T15:30", "${date}T20:00")}}}"""

        fun usDay(date: String, next: String) =
            """{"date":"$date",
                "dayMarket":${session("${date}T09:00", "${date}T16:50")},
                "preMarket":${session("${date}T17:00", "${date}T22:30")},
                "regularMarket":${session("${date}T22:30", "${next}T05:00")},
                "afterMarket":${session("${next}T05:00", "${next}T07:00")}}"""

        private fun session(start: String, end: String) =
            """{"startTime":"$start:00+09:00","endTime":"$end:00+09:00"}"""
    }
}
