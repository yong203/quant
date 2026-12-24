package io.github.yong203.quant.monitor

import java.math.BigDecimal
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 비교하는 직전 거래일 수. */
val PERIODS = listOf(20, 40, 60, 120, 240)

private const val RATE_PERIOD = 20

/**
 * 투자자별 수량의 합에 대한 일봉 거래량의 비가 이 안이면 두 기록의 주식 단위가 같다.
 * 단위가 같아도 투자자별 기록이 조금 적어 비가 1.2쯤 되는 날이 있고, 액면분할이나 병합은 비가 2배나 절반으로 벌어진다.
 */
private val SAME_UNIT = 0.7..1.4

/**
 * 어떤 값이 직전 n거래일 가운데 어디쯤인지.
 *
 * @property position 최저보다 낮으면 0, 가운데면 0.5, 최고보다 높으면 1. 같은 날은 절반으로 센다.
 * @property level [position]을 0~100으로 반올림한 값. 0과 100은 모든 날보다 낮거나 높을 때만 쓴다.
 * @property z 평균에서 표본 표준편차의 몇 배만큼 떨어졌는지. 표준편차가 0이면 null.
 */
class Score(val position: Double, val level: Int, val z: Double?)

/** 다 끝난 하루치가 아닌 오늘 값. */
enum class Partial(val title: String) {
    /** 나중에 확정되면서 달라질 수 있다. */
    PROVISIONAL("잠정"),

    /** 장이 끝날 때까지 커지기만 한다. */
    INTRADAY("장중"),
}

/**
 * 계기판 한 열.
 *
 * @property scores [PERIODS] 순서. 날짜가 모자라면 null.
 * @property asOf 오늘이 아닌 거래일의 값이면 그 날짜.
 * @property partial 다 끝난 하루치면 null.
 * @property sums [PERIODS] 순서의 순매수 수량 합계. 구하지 않았거나 알 수 없으면 null.
 * @property value [scores]가 비교한 소수 비율. 가격과 거래량처럼 비율이 아니거나 값이 없으면 null.
 */
class Gauge(
    val scores: List<Score?>,
    val asOf: LocalDate? = null,
    val partial: Partial? = null,
    val value: Double? = null,
    val sums: List<BigDecimal?> = NO_SUMS,
)

/**
 * @property volumeRate 장중에 오늘 거래량이 직전 20거래일 평균의 몇 배인지. 장이 끝났으면 null.
 */
class Gauges(val columns: Map<Measure, Gauge>, val volumeRate: BigDecimal?)

private val NO_SUMS = PERIODS.map { null }

private val EMPTY = Gauge(PERIODS.map { null })

/** 하루의 값. */
private class DayValue(val day: Long, val value: Double, val partial: Partial? = null)

/**
 * @param price 현재가. [priceDay]는 그 시세가 속한 거래일.
 * @param today 지금의 거래일. 알 수 없으면 null이고, 그때는 어떤 값도 오늘 것으로 보지 않는다.
 * @param measures 그 종목의 시장에 있는 항목. 아직 받지 못한 항목은 빈 계기판이다.
 * @param sums 순매수 항목의 기간 합계도 구할지.
 */
fun gauges(
    history: History,
    price: BigDecimal?,
    priceDay: LocalDate?,
    today: LocalDate?,
    measures: Collection<Measure>,
    sums: Boolean,
): Gauges {
    val bars = history.bars.value
    return Gauges(
        columns = measures.associateWith { measure ->
            when (measure) {
                Measure.PRICE -> priceGauge(bars, price, priceDay, today)
                Measure.CHANGE -> changeGauge(bars, price, priceDay, today)
                Measure.RANGE -> gauge(ranges(bars, today), today)
                Measure.VOLUME -> volumeGauge(bars, today)
                Measure.INDIVIDUAL, Measure.FOREIGNER, Measure.INSTITUTION, Measure.PENSION, Measure.PROGRAM ->
                    gauge(netShares(history, measure, today), today, if (sums) netSums(history, measure) else NO_SUMS)
                Measure.FOREIGN_HOLDING, Measure.SHORT_SELLING, Measure.CREDIT -> gauge(rates(history, measure), today)
            }
        },
        volumeRate = bars?.takeIf { it.day == today }?.let(::volumeRate),
    )
}

/** 정규분포로 환산하지 않고 [previous]와 직접 비교한다. */
fun score(value: Double, previous: List<Double>): Score {
    val lower = previous.count { it < value }
    val higher = previous.count { it > value }
    return score(lower, higher, previous.size, zScore(value, previous))
}

/** 비교한 [count]일 가운데 [lower]일은 더 낮고 [higher]일은 더 높을 때. */
fun score(lower: Int, higher: Int, count: Int, z: Double?): Score {
    // 절반으로 센 날까지 정수로 두어 반올림이 소수 오차에 흔들리지 않게 한다.
    val halves = 2 * lower + (count - lower - higher)
    val level = when (halves) {
        0 -> 0
        2 * count -> 100
        else -> (halves * 100 / (2.0 * count)).roundToInt().coerceIn(1, 99)
    }
    return Score(halves / (2.0 * count), level, z)
}

private fun zScore(value: Double, previous: List<Double>): Double? {
    // 같은 값만 있어도 평균의 반올림 오차로 표준편차가 0이 아니게 나올 수 있다.
    if (previous.all { it == previous[0] }) return null
    val mean = previous.average()
    val deviation = sqrt(previous.sumOf { (it - mean) * (it - mean) } / (previous.size - 1))
    return (value - mean) / deviation
}

private fun scores(value: Double, previous: List<Double>): List<Score?> = PERIODS.map { count ->
    if (previous.size < count) null else score(value, previous.takeLast(count))
}

/** 마지막 날을 그 전의 확정된 날들과 비교한다. */
private fun gauge(days: List<DayValue>, today: LocalDate?, sums: List<BigDecimal?> = NO_SUMS): Gauge {
    val last = days.lastOrNull() ?: return Gauge(EMPTY.scores, sums = sums)
    val previous = days.dropLast(1).filter { it.partial == null }.map { it.value }
    return Gauge(scores(last.value, previous), asOf(last.day, today), last.partial, last.value, sums)
}

/** 시세의 거래일 [day]보다 앞선 봉. 기록보다 새 거래일의 시세면 그 전날의 확정된 종가가 아직 없어 null이다. */
private fun barsBefore(bars: Daily<Bar>?, day: LocalDate?): List<Bar>? =
    if (bars == null || day == null || day > bars.day) null else bars.items.filter { it.key < day.toEpochDay() }

/** 새 거래일에 아직 체결이 없으면 시세는 전 거래일 [day]의 것이다. */
private fun priceGauge(bars: Daily<Bar>?, price: BigDecimal?, day: LocalDate?, today: LocalDate?): Gauge {
    val previous = barsBefore(bars, day)
    if (price == null || day == null || previous == null) return EMPTY
    return Gauge(scores(price.toDouble(), previous.map { it.close.toDouble() }), asOf(day.toEpochDay(), today))
}

/** 봉마다 바로 전 거래일의 종가로 나눈 값. 전날 봉이 없는 첫 봉은 뺀다. */
private fun perPreviousClose(bars: List<Bar>, value: (Bar, previousClose: Double) -> Double): List<Pair<Bar, Double>> =
    bars.zipWithNext().mapNotNull { (before, bar) ->
        before.close.toDouble().takeIf { it > 0 }?.let { bar to value(bar, it) / it }
    }

private fun changeGauge(bars: Daily<Bar>?, price: BigDecimal?, day: LocalDate?, today: LocalDate?): Gauge {
    val previous = barsBefore(bars, day)
    val close = previous?.lastOrNull()?.close?.toDouble()?.takeIf { it > 0 }
    if (price == null || day == null || close == null) return EMPTY
    val change = (price.toDouble() - close) / close
    val changes = perPreviousClose(previous) { bar, before -> bar.close.toDouble() - before }
    return Gauge(scores(change, changes.map { it.second }), asOf(day.toEpochDay(), today), value = change)
}

/** 오늘 것은 장중에도 쓴다. 거래일이 바뀐 뒤에 남은 전날의 덜 끝난 값은 쓰지 않는다. */
private fun ranges(bars: Daily<Bar>?, today: LocalDate?): List<DayValue> {
    if (bars == null) return emptyList()
    val last = bars.day.toEpochDay()
    return perPreviousClose(bars.items) { bar, _ -> (bar.high - bar.low).toDouble() }.mapNotNull { (bar, range) ->
        when {
            bar.key < last || bar.key == last && bars.finished -> DayValue(bar.key, range)
            bar.key == today?.toEpochDay() -> DayValue(bar.key, range, Partial.INTRADAY)
            else -> null
        }
    }
}

/** 장중의 거래량은 하루치가 아니므로 마지막으로 끝난 거래일을 그 전과 비교한다. */
private fun volumeGauge(bars: Daily<Bar>?, today: LocalDate?): Gauge {
    if (bars == null) return EMPTY
    val last = bars.day.toEpochDay()
    val volumes = bars.items.filter { it.key < last || bars.finished && it.key == last }
        .mapNotNull { bar -> bar.volume?.let { bar.key to it.toDouble() } }
    val (day, volume) = volumes.lastOrNull() ?: return EMPTY
    return Gauge(scores(volume, volumes.dropLast(1).map { it.second }), asOf(day, today))
}

private fun volumeRate(bars: Daily<Bar>): BigDecimal? {
    if (bars.finished) return null
    val today = bars.day.toEpochDay()
    val volume = bars.items.find { it.key == today }?.volume ?: return null
    val previous = bars.items.filter { it.key < today }.mapNotNull { it.volume?.toDouble() }.takeLast(RATE_PERIOD)
    val average = previous.average()
    return if (previous.size < RATE_PERIOD || average == 0.0) null else BigDecimal(volume.toDouble() / average)
}

private fun History.days(source: Source) = trends[source]?.value?.items.orEmpty()

/** 순매수를 그날 거래량으로 나눈 값. 잠정치는 오늘 것만 쓴다. */
private fun netShares(history: History, measure: Measure, today: LocalDate?): List<DayValue> {
    val investors = history.days(Source.INVESTORS).associateBy { it.key }
    val todayKey = today?.toEpochDay()
    val todayBar = history.bars.value?.items?.find { it.key == todayKey }

    // 확정된 날은 투자자별 기록의 거래량을 써서 액면분할에도 비율이 어긋나지 않는다.
    fun volume(day: Long): BigDecimal? {
        val confirmed = investors[day]?.takeIf { it.confirmed }
        return if (confirmed != null) confirmed.volume else todayBar?.volume?.takeIf { day == todayKey }
    }
    return history.days(measure.sources.last()).mapNotNull { day ->
        val net = day.values[measure] ?: return@mapNotNull null
        val volume = volume(day.key)?.takeIf { it.signum() > 0 } ?: return@mapNotNull null
        if (!day.confirmed && day.key != todayKey) return@mapNotNull null
        DayValue(day.key, net.toDouble() / volume.toDouble(), Partial.PROVISIONAL.takeUnless { day.confirmed })
    }
}

/**
 * 마지막으로 확정된 날까지 기간마다 순매수 수량을 더한 값. [PERIODS] 순서.
 *
 * 거래일은 일봉으로 센다. 기간 안에 확정된 값이 없는 거래일이 있으면 건너뛰지 않고 null로 둔다.
 * 토스의 투자자별 수량은 수정되지 않은 값이라, 액면분할이나 병합 전의 날이 끼면 단위가 달라 더하지 않는다.
 */
private fun netSums(history: History, measure: Measure): List<BigDecimal?> {
    val bars = history.bars.value ?: return NO_SUMS
    val days = history.days(measure.sources.last()).associateBy { it.key }
    val investors = history.days(Source.INVESTORS).associateBy { it.key }

    // 거래정지처럼 거래가 없던 날은 0주다. 프로그램은 그런 날의 기록이 아예 없다.
    fun isIdle(bar: Bar) = bar.volume?.signum() == 0 && (bar.key < bars.day.toEpochDay() || bars.finished)
    fun net(bar: Bar) = if (isIdle(bar)) BigDecimal.ZERO else days[bar.key]?.takeIf { it.confirmed }?.values?.get(measure)

    // 수정된 거래량은 마지막 봉의 주식 단위를 따르므로 마지막 봉은 견주지 않는다. 장중이면 거래량이 덜 쌓여 견줄 수도 없다.
    fun hasSameUnit(bar: Bar): Boolean {
        if (isIdle(bar) || bar.key == bars.items.last().key) return true
        val total = investors[bar.key]?.volume?.toDouble() ?: return false
        return total > 0 && bar.volume != null && bar.volume.toDouble() / total in SAME_UNIT
    }
    val end = bars.items.indexOfLast { net(it) != null } + 1
    return PERIODS.map { count ->
        if (end < count) return@map null
        val period = bars.items.subList(end - count, end)
        val nets = period.mapNotNull(::net)
        if (nets.size == count && period.all(::hasSameUnit)) nets.sumOf { it } else null
    }
}

/** 토스가 비율로 주는 값. 비어 있는 날은 0이 아니라 없는 날이다. */
private fun rates(history: History, measure: Measure): List<DayValue> =
    history.days(measure.sources.last()).mapNotNull { day ->
        day.values[measure]?.let { DayValue(day.key, it.toDouble()) }
    }

private fun asOf(day: Long, today: LocalDate?): LocalDate? = LocalDate.ofEpochDay(day).takeIf { it != today }
