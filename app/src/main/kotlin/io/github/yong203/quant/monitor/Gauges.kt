package io.github.yong203.quant.monitor

import java.math.BigDecimal
import java.time.LocalDate
import kotlin.math.sqrt

/** 비교하는 직전 거래일 수. */
val PERIODS = listOf(20, 40, 60, 120, 240)

private const val RATE_PERIOD = 20

/**
 * 하루치 순매수 거래량.
 *
 * @property day 거래일의 epoch day.
 * @property confirmed 거짓이면 장중 잠정치다.
 * @property volume 같은 기록에서 구한 그날 전체 거래량. 잠정치처럼 알 수 없으면 null.
 */
class InvestorFlow(
    val day: Long,
    val foreigner: BigDecimal,
    val institution: BigDecimal,
    val confirmed: Boolean,
    val volume: BigDecimal?,
)

/**
 * 한 종목의 일별 기록.
 *
 * @property day 조회할 때의 거래일.
 * @property finished 조회할 때 [day]의 장이 모두 끝나 있었는지. 거짓이면 [day]의 거래량은 하루치가 아니다.
 * @property bars 오래된 순서.
 * @property flows 오래된 순서. 투자자별 기록이 없는 시장이면 null.
 * @property olderBars 더 오래된 봉을 이어 받을 때 쓸 값. 필요한 만큼 받았으면 null. [olderFlows]도 같다.
 */
class History(
    val day: LocalDate,
    val finished: Boolean,
    val bars: List<Bar>,
    val flows: List<InvestorFlow>?,
    val olderBars: String? = null,
    val olderFlows: String? = null,
) {
    /** 거짓이면 아직 이어 받는 중이라 긴 기간은 비어 있을 수 있다. */
    val complete get() = olderBars == null && olderFlows == null
}

/**
 * 어떤 값이 직전 n거래일 가운데 어디쯤인지.
 *
 * @property position 최저보다 낮으면 0, 가운데면 0.5, 최고보다 높으면 1. 같은 날은 절반으로 센다.
 * @property high 가운데거나 그보다 높은지. [tail]이 상위인지 하위인지를 정한다.
 * @property tail 지금 값을 넣은 n+1개에서 [high]면 위에서, 아니면 아래에서 센 순위의 비율. 0.5를 넘지 않는다.
 * @property z 평균에서 표본 표준편차의 몇 배만큼 떨어졌는지. 표준편차가 0이면 null.
 */
class Score(val position: Double, val high: Boolean, val tail: Double, val z: Double?)

/**
 * 계기판 한 열.
 *
 * @property scores [PERIODS] 순서. 날짜가 모자라면 null.
 * @property asOf 오늘이 아닌 거래일의 값이면 그 날짜.
 * @property provisional 장중 잠정치인지.
 * @property netShare 투자자 열에서 [scores]가 비교한 값. 그날 거래량 가운데 순매수의 소수 비율이고, 없으면 null.
 */
class Gauge(
    val scores: List<Score?>,
    val asOf: LocalDate? = null,
    val provisional: Boolean = false,
    val netShare: Double? = null,
)

/**
 * @property foreigner 투자자별 기록이 없는 시장이면 null. [institution]도 같다.
 * @property volumeRate 장중에 오늘 거래량이 직전 20거래일 평균의 몇 배인지. 장이 끝났으면 null.
 */
class Gauges(
    val price: Gauge,
    val volume: Gauge,
    val foreigner: Gauge?,
    val institution: Gauge?,
    val volumeRate: BigDecimal?,
)

private val EMPTY = Gauge(PERIODS.map { null })

/**
 * @param price 현재가. [priceDay]는 그 시세가 속한 거래일.
 * @param today 지금의 거래일. 알 수 없으면 null이고, 그때는 어떤 값도 오늘 것으로 보지 않는다.
 * @param hasFlows [history]를 받기 전에 투자자 열을 둘지.
 */
fun gauges(
    history: History?,
    price: BigDecimal?,
    priceDay: LocalDate?,
    today: LocalDate?,
    hasFlows: Boolean,
): Gauges {
    if (history == null) {
        val flow = EMPTY.takeIf { hasFlows }
        return Gauges(EMPTY, EMPTY, flow, flow, volumeRate = null)
    }
    return Gauges(
        price = priceGauge(history, price, priceDay),
        volume = volumeGauge(history, today),
        foreigner = history.flows?.let { flowGauge(history, it, today, InvestorFlow::foreigner) },
        institution = history.flows?.let { flowGauge(history, it, today, InvestorFlow::institution) },
        volumeRate = volumeRate(history).takeIf { history.day == today },
    )
}

/** 정규분포로 환산하지 않고 [previous]와 직접 비교해 순위를 센다. */
fun score(value: Double, previous: List<Double>): Score {
    val lower = previous.count { it < value }
    val higher = previous.count { it > value }
    return rankScore(lower, higher, previous.size, zScore(value, previous))
}

/** 비교한 [count]일 가운데 [lower]일은 더 낮고 [higher]일은 더 높을 때의 위치와 순위. */
fun rankScore(lower: Int, higher: Int, count: Int, z: Double?): Score {
    val high = lower >= higher
    return Score(
        position = (lower + (count - lower - higher) / 2.0) / count,
        high = high,
        tail = (((if (high) higher else lower) + 1.0) / (count + 1)).coerceAtMost(0.5),
        z = z,
    )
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

private fun priceGauge(history: History, price: BigDecimal?, day: LocalDate?): Gauge {
    // 기록보다 새 거래일의 시세면 그 전날의 확정된 종가가 아직 없다.
    if (price == null || day == null || day > history.day) return EMPTY
    val closes = history.bars.filter { it.key < day.toEpochDay() }.map { it.close.toDouble() }
    return Gauge(scores(price.toDouble(), closes))
}

/** 장중의 거래량은 하루치가 아니므로 마지막으로 끝난 거래일을 그 전과 비교한다. */
private fun volumeGauge(history: History, today: LocalDate?): Gauge {
    val last = history.day.toEpochDay()
    val volumes = history.bars.filter { it.key < last || history.finished && it.key == last }
        .mapNotNull { bar -> bar.volume?.let { bar.key to it.toDouble() } }
    val (day, volume) = volumes.lastOrNull() ?: return EMPTY
    return Gauge(scores(volume, volumes.dropLast(1).map { it.second }), asOf(day, today))
}

private fun volumeRate(history: History): BigDecimal? {
    if (history.finished) return null
    val today = history.day.toEpochDay()
    val volume = history.bars.find { it.key == today }?.volume ?: return null
    val previous = history.bars.filter { it.key < today }.mapNotNull { it.volume?.toDouble() }.takeLast(RATE_PERIOD)
    val average = previous.average()
    return if (previous.size < RATE_PERIOD || average == 0.0) null else BigDecimal(volume.toDouble() / average)
}

/**
 * 순매수를 그날 거래량으로 나눠 비교한다. 확정된 날은 순매수와 같은 기록의 거래량을 써서 액면분할에도 비율이 어긋나지 않는다.
 * 잠정치는 오늘 것만 일봉 거래량으로 나눠 쓰고, 쓸 수 없으면 마지막 확정일을 쓴다.
 */
private fun flowGauge(
    history: History,
    flows: List<InvestorFlow>,
    today: LocalDate?,
    net: (InvestorFlow) -> BigDecimal,
): Gauge {
    val todayVolume = history.bars.find { it.key == today?.toEpochDay() }?.volume
    val shares = flows.mapNotNull { flow ->
        val volume = when {
            flow.confirmed -> flow.volume
            flow.day == today?.toEpochDay() -> todayVolume
            else -> null
        }
        volume?.takeIf { it.signum() > 0 }?.let { flow to net(flow).toDouble() / it.toDouble() }
    }
    val (flow, share) = shares.lastOrNull() ?: return EMPTY
    return Gauge(
        scores = scores(share, shares.dropLast(1).map { it.second }),
        asOf = asOf(flow.day, today),
        provisional = !flow.confirmed,
        netShare = share,
    )
}

private fun asOf(day: Long, today: LocalDate?): LocalDate? = LocalDate.ofEpochDay(day).takeIf { it != today }
