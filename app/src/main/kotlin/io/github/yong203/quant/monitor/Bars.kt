package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Candle
import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.TossClient
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

private const val MINUTE_SECONDS = 60L

enum class ChartInterval(val code: String, val title: String) {
    DAY("1d", "일봉"),
    MINUTE("1m", "1분봉"),
}

/**
 * 봉 하나.
 *
 * @property key 순서와 중복을 가리는 값. 일봉은 거래일의 epoch day, 분봉은 봉이 끝나는 시각의 epoch minute.
 * @property volume 체결을 더해서는 알 수 없으므로 REST로 받기 전에는 null이다.
 */
data class Bar(
    override val key: Long,
    val open: BigDecimal,
    val high: BigDecimal,
    val low: BigDecimal,
    val close: BigDecimal,
    val volume: BigDecimal?,
) : Keyed

fun Candle.toBar(interval: ChartInterval, country: Country) = Bar(
    key = when (interval) {
        ChartInterval.DAY -> date(country).toEpochDay()
        ChartInterval.MINUTE -> Math.floorDiv(timestamp.toEpochSecond(), MINUTE_SECONDS)
    },
    open = openPrice,
    high = highPrice,
    low = lowPrice,
    close = closePrice,
    volume = volume,
)

/**
 * @property bars 오래된 순서.
 * @property older 더 오래된 봉을 받을 때 쓸 값. 끝까지 받았으면 null.
 */
class BarPage(val bars: List<Bar>, val older: String?)

/** 최신 봉부터, [before]가 있으면 그 위치부터 [count]개를 받는다. */
suspend fun TossClient.bars(
    symbol: String,
    country: Country,
    interval: ChartInterval,
    count: Int,
    before: String? = null,
): BarPage {
    val page = candles(symbol, interval.code, count, before)
    val bars = page.candles.map { it.toBar(interval, country) }.distinctBy { it.key }
    // 다음 위치가 요청한 위치 그대로면 더 받을 것이 없다.
    return BarPage(bars.sortedBy { it.key }, page.nextBefore.takeUnless { it == before })
}

/** 분봉이 시작하는 시각. */
fun Bar.minuteStart(): Instant = Instant.ofEpochSecond((key - 1) * MINUTE_SECONDS)

/** 분봉은 `[끝 - 1분, 끝)`의 체결을 모으므로 정각의 체결은 다음 봉에 속한다. */
fun minuteKey(at: Instant): Long = Math.floorDiv(at.epochSecond, MINUTE_SECONDS) + 1

/** 화면에 쓸 현지 시각. 일봉은 거래일의 자정이다. */
fun Bar.localTime(interval: ChartInterval, country: Country): LocalDateTime = when (interval) {
    ChartInterval.DAY -> LocalDate.ofEpochDay(key).atStartOfDay()
    ChartInterval.MINUTE -> LocalDateTime.ofInstant(Instant.ofEpochSecond(key * MINUTE_SECONDS), country.zone)
}

/** [key] 이상인 첫 봉의 위치. 없으면 목록 크기. 봉은 오래된 순서다. */
fun List<Bar>.positionOf(key: Long): Int {
    val found = binarySearchBy(key) { it.key }
    return if (found >= 0) found else -found - 1
}

/**
 * [fetched]가 걸친 구간은 새로 받은 값으로 바꾼다.
 * 그보다 최신인 봉은 체결로 만든 것이라 서버에 아직 없을 수 있으므로 남긴다.
 */
fun mergeBars(existing: List<Bar>, fetched: List<Bar>): List<Bar> {
    if (fetched.isEmpty()) return existing
    val older = existing.subList(0, existing.positionOf(fetched.first().key))
    val newer = existing.subList(existing.positionOf(fetched.last().key + 1), existing.size)
    return older + fetched + newer
}

/** [older]에서 이미 있는 봉과 겹치는 것을 빼고 앞에 붙인다. */
fun prependBars(older: List<Bar>, existing: List<Bar>): List<Bar> {
    val first = existing.firstOrNull()?.key ?: return older
    return older.subList(0, older.positionOf(first)) + existing
}

/** 마지막 봉의 가격을 움직이거나 새 봉을 만든다. 지난 봉에 늦게 온 체결은 REST 값에 맡긴다. */
fun applyTrade(bars: List<Bar>, key: Long, price: BigDecimal): List<Bar> {
    val last = bars.lastOrNull()
    return when {
        last == null || key > last.key -> bars + Bar(key, price, price, price, price, volume = null)
        key < last.key -> bars
        else -> bars.dropLast(1) + last.copy(high = last.high.max(price), low = last.low.min(price), close = price)
    }
}
