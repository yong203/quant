package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.CalendarPage
import io.github.yong203.quant.toss.Candle
import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.KrDay
import io.github.yong203.quant.toss.SessionTime
import io.github.yong203.quant.toss.UsDay
import java.math.BigDecimal
import java.math.MathContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

enum class MarketPhase { REGULAR, EXTENDED, CLOSED }

data class MarketStatus(val name: String, val phase: MarketPhase)

class MarketSession(val status: MarketStatus, val start: Instant, val end: Instant)

/** [sessions]가 비어 있으면 휴장일이다. */
class MarketDay(val date: LocalDate, val sessions: List<MarketSession>)

/** 전 영업일, 오늘, 다음 영업일의 거래 시간. */
class MarketCalendar(private val country: Country, private val days: List<MarketDay>) {

    /**
     * [now]의 거래일과 장 상태를 이 달력으로 알 수 있는지. 전 영업일이 시작할 때부터 다음 영업일이 끝날 때까지다.
     * 그 뒤에 언제 새 거래일이 시작하는지는 새 달력을 받아야 안다.
     */
    fun covers(now: Instant): Boolean {
        val sessions = days.flatMap { it.sessions }
        return sessions.any { it.start <= now } && sessions.any { now < it.end }
    }

    /**
     * [at]의 시세가 속한 거래일. 그때까지 마지막으로 시작한 거래일이므로 장이 열리기 전이나 휴장일이면 전 영업일이다.
     * 미국 데이마켓은 현지 날짜로 전날 저녁에 시작해 날짜만으로는 거래일을 알 수 없다.
     */
    fun tradingDay(at: Instant): LocalDate =
        days.filter { day -> day.sessions.any { it.start <= at } }.maxOfOrNull { it.date } ?: dateOutsideCalendar(at)

    /** 거래일 [day]의 장이 [now]에 모두 끝났는지. */
    fun isFinished(day: LocalDate, now: Instant): Boolean =
        days.none { it.date == day && it.sessions.any { session -> now < session.end } }

    /** 달력이 [now]를 덮지 못하면 null. */
    fun status(now: Instant): MarketStatus? {
        if (!covers(now)) return null
        days.flatMap { it.sessions }.find { now >= it.start && now < it.end }?.let { return it.status }
        val today = now.atZone(country.zone).toLocalDate()
        val holiday = days.any { it.date == today && it.sessions.isEmpty() }
        return MarketStatus(if (holiday) "휴장" else "거래 시간 외", MarketPhase.CLOSED)
    }

    /** 달력보다 오래된 시세. 미국은 현지 20시부터 다음 거래일의 데이마켓이다. */
    private fun dateOutsideCalendar(at: Instant): LocalDate {
        val local = at.atZone(country.zone)
        return when (country) {
            Country.KR -> local.toLocalDate()
            Country.US -> local.toLocalDateTime().plusHours(4).toLocalDate()
        }
    }

    companion object {
        private const val REGULAR = "정규장"

        fun kr(page: CalendarPage<KrDay>) = MarketCalendar(
            Country.KR,
            page.days.map { day ->
                val hours = day.integrated
                day(
                    day.date,
                    "프리마켓" to hours?.preMarket,
                    REGULAR to hours?.regularMarket,
                    "애프터마켓" to hours?.afterMarket,
                )
            },
        )

        fun us(page: CalendarPage<UsDay>) = MarketCalendar(
            Country.US,
            page.days.map { day ->
                day(
                    day.date,
                    "데이마켓" to day.dayMarket,
                    "프리마켓" to day.preMarket,
                    REGULAR to day.regularMarket,
                    "애프터마켓" to day.afterMarket,
                )
            },
        )

        private fun day(date: LocalDate, vararg sessions: Pair<String, SessionTime?>) = MarketDay(
            date,
            sessions.mapNotNull { (name, time) ->
                val phase = if (name == REGULAR) MarketPhase.REGULAR else MarketPhase.EXTENDED
                time?.let { MarketSession(MarketStatus(name, phase), it.startTime.toInstant(), it.endTime.toInstant()) }
            },
        )
    }
}

/** [tradingDay]보다 앞선 가장 최근 일봉의 종가. 상장 첫날처럼 앞선 봉이 없으면 null. */
fun previousClose(candles: List<Candle>, country: Country, tradingDay: LocalDate): BigDecimal? =
    candles.map { it.date(country) to it.closePrice }
        .filter { (date, _) -> date < tradingDay }
        .maxByOrNull { (date, _) -> date }
        ?.second

/** 일봉 시각은 거래일의 현지 자정이다. 다른 오프셋으로 표기돼 있으면 현지 시각으로 바꿔 날짜를 읽는다. */
internal fun Candle.date(country: Country): LocalDate =
    if (timestamp.toLocalTime() == LocalTime.MIDNIGHT) {
        timestamp.toLocalDate()
    } else {
        timestamp.atZoneSameInstant(country.zone).toLocalDate()
    }

/** 소수 비율. 0.01이면 1%. */
fun changeRate(price: BigDecimal, previousClose: BigDecimal): BigDecimal? =
    if (previousClose.signum() == 0) null else (price - previousClose).divide(previousClose, MathContext.DECIMAL64)
