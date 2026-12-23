package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import java.math.BigDecimal
import java.time.LocalDate

/**
 * 따로 조회하는 일별 기록.
 *
 * @property live 장중에도 바뀌는지. 거짓이면 저녁이나 다음 날 새벽에만 바뀐다.
 */
enum class Source(val live: Boolean) {
    BARS(live = true),
    INVESTORS(live = true),
    PROGRAM(live = true),
    SHORT_SELLING(live = false),
    CREDIT(live = false);

    /** 일봉 말고는 국내 종목에만 있다. */
    fun covers(country: Country) = this == BARS || country == Country.KR
}

/** 시간 순서가 있는 기록. */
interface Keyed {
    val key: Long
}

/**
 * 일봉이 아닌 하루치 기록.
 *
 * @property key 거래일의 epoch day.
 * @property values 순매수는 수량, 나머지는 소수 비율. 아직 나오지 않은 항목은 null.
 * @property volume 투자자별 기록에서 구한 그날 전체 거래량. 잠정치처럼 알 수 없으면 null.
 * @property confirmed 거짓이면 장중 잠정치다.
 */
class TrendDay(
    override val key: Long,
    val values: Map<Measure, BigDecimal?>,
    val volume: BigDecimal? = null,
    val confirmed: Boolean = true,
) : Keyed

/**
 * 한 종목의 한 가지 일별 기록.
 *
 * @property day 조회할 때의 거래일.
 * @property finished 조회할 때 [day]의 장이 모두 끝나 있었는지. 거짓이면 [day]의 거래량은 하루치가 아니다.
 * @property items 오래된 순서.
 * @property older 더 오래된 기록을 이어 받을 때 쓸 값. 필요한 만큼 받았으면 null이고, 그 전에는 긴 기간이 비어 있을 수 있다.
 */
class Daily<out T>(val day: LocalDate, val finished: Boolean, val items: List<T>, val older: String? = null) {
    val state get() = DayState(day, finished)
}

/** 한 종목의 일별 기록. 종류마다 따로 받고 따로 실패한다. */
data class History(
    val bars: Feed<Daily<Bar>> = Feed(),
    val trends: Map<Source, Feed<Daily<TrendDay>>> = emptyMap(),
) {
    operator fun get(source: Source): Feed<Daily<Keyed>> = if (source == Source.BARS) bars else trends[source] ?: Feed()

    /** [measure]에 쓰는 기록을 모두 계속 갱신하고 있는지. */
    fun isFresh(measure: Measure) = measure.sources.all { get(it).fresh }

    fun hasFailed(measure: Measure) = measure.sources.any { get(it).error != null }

    /** [stale]의 값을 멈춘 것으로 둔다. */
    fun stopped(stale: (Source) -> Boolean) = History(
        bars = if (stale(Source.BARS)) bars.copy(fresh = false) else bars,
        trends = trends.mapValues { (source, feed) -> if (stale(source)) feed.copy(fresh = false) else feed },
    )
}
