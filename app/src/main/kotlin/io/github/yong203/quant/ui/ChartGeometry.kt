package io.github.yong203.quant.ui

import io.github.yong203.quant.monitor.Bar
import io.github.yong203.quant.monitor.ChartInterval
import io.github.yong203.quant.monitor.localTime
import io.github.yong203.quant.monitor.positionOf
import io.github.yong203.quant.toss.Country
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10

/**
 * 봉을 오른쪽 끝에 맞춰 늘어놓는 가로 좌표.
 *
 * @property slot 봉 하나가 차지하는 폭.
 * @property anchor 오른쪽 끝에 걸린 봉. null이면 최신 봉을 따라간다. 봉의 순서가 아니라 key로 기억하므로
 * 과거 봉이 앞에 붙거나 새 봉이 생겨도 보던 자리가 움직이지 않는다.
 * @property hidden [anchor] 봉이 오른쪽 끝을 넘어간 비율.
 */
data class Viewport(val slot: Float, val anchor: Long? = null, val hidden: Float = 0f) {

    /** 오른쪽 끝 너머에 있는 봉 수. */
    fun scroll(bars: List<Bar>): Float {
        if (anchor == null || bars.isEmpty()) return 0f
        return bars.lastIndex - bars.positionOf(anchor).coerceAtMost(bars.lastIndex) + hidden
    }

    /** [index]번째 봉의 가운데. */
    fun x(index: Int, bars: List<Bar>, width: Float): Float =
        width - (bars.lastIndex - index - scroll(bars) + 0.5f) * slot

    /** 조금이라도 보이는 봉. */
    fun visible(bars: List<Bar>, width: Float): IntRange {
        if (bars.isEmpty()) return IntRange.EMPTY
        val scroll = scroll(bars)
        val last = bars.lastIndex - floor(scroll).toInt()
        val first = bars.size - ceil(scroll + width / slot).toInt()
        return first.coerceIn(0, bars.lastIndex)..last.coerceIn(0, bars.lastIndex)
    }

    /** [x]에 있는 봉. 봉이 없는 곳이면 가장 가까운 봉. */
    fun indexAt(x: Float, bars: List<Bar>, width: Float): Int? {
        val visible = visible(bars, width)
        if (visible.isEmpty()) return null
        val fromRight = floor((width - x) / slot + scroll(bars)).toInt()
        return (bars.lastIndex - fromRight).coerceIn(visible)
    }

    /** 손가락이 오른쪽으로 [dx]만큼 가면 과거가 나온다. */
    fun pan(dx: Float, bars: List<Bar>, width: Float): Viewport = scrolledTo(scroll(bars) + dx / slot, bars, width)

    /** [focusX] 아래의 봉을 그 자리에 두고 확대한다. */
    fun zoom(factor: Float, focusX: Float, bars: List<Bar>, width: Float, slots: ClosedFloatingPointRange<Float>): Viewport {
        val target = (slot * factor).coerceIn(slots)
        val fromRight = width - focusX
        return copy(slot = target).scrolledTo(scroll(bars) + fromRight / slot - fromRight / target, bars, width)
    }

    private fun scrolledTo(scroll: Float, bars: List<Bar>, width: Float): Viewport {
        val limited = scroll.coerceIn(0f, (bars.size - width / slot).coerceAtLeast(0f))
        if (limited == 0f) return Viewport(slot)
        val beyond = floor(limited).toInt().coerceAtMost(bars.lastIndex)
        return Viewport(slot, bars[bars.lastIndex - beyond].key, limited - beyond)
    }
}

/** 값의 범위를 세로 좌표로 바꾼다. 큰 값이 위다. */
class VerticalScale(val min: Double, val max: Double, private val top: Float, private val height: Float) {
    fun y(value: Double): Float = top + ((max - value) / (max - min) * height).toFloat()

    companion object {
        private const val PADDING = 0.05

        /** 봉이 위아래 끝에 닿지 않게 여유를 둔다. 가격이 하나뿐이면 위아래로 1%를 벌린다. */
        fun ofPrices(bars: List<Bar>, top: Float, height: Float): VerticalScale {
            val low = bars.minOf { it.low.toDouble() }
            val high = bars.maxOf { it.high.toDouble() }
            val padding = if (high > low) (high - low) * PADDING else maxOf(high * 0.01, 0.01)
            return VerticalScale(low - padding, high + padding, top, height)
        }
    }
}

private val TICK_STEPS = listOf("1", "2", "2.5", "5", "10", "20").map(::BigDecimal)

/**
 * [min]과 [max] 사이를 1, 2, 2.5, 5의 배수로 끊은 눈금. [maxCount]개를 넘지 않는 가장 촘촘한 간격을 고르므로
 * 대개 그 절반보다 많이 나온다. 간격은 표시할 수 있는 [minStep]의 배수다.
 */
fun priceTicks(min: Double, max: Double, maxCount: Int, minStep: BigDecimal): List<BigDecimal> {
    if (max <= min || maxCount < 1) return emptyList()
    val exponent = floor(log10((max - min) / maxCount)).toInt()
    val ticks = TICK_STEPS.asSequence()
        .map { it.scaleByPowerOfTen(exponent) }
        .filter { it >= minStep && it.remainder(minStep).signum() == 0 }
        .map { ticksEvery(it, min, max) }
        .find { it.size <= maxCount }
    return ticks ?: ticksEvery(minStep, min, max)
}

private fun ticksEvery(step: BigDecimal, min: Double, max: Double): List<BigDecimal> {
    val first = BigDecimal.valueOf(min).divide(step, 0, RoundingMode.CEILING) * step
    return generateSequence(first) { it + step }.takeWhile { it.toDouble() <= max }.toList()
}

class TimeLabel(val index: Int, val text: String)

private val DAY_UNITS = listOf<(LocalDateTime) -> Long>(
    { it.toLocalDate().toEpochDay() },
    // 1970-01-01은 목요일이라 3을 더하면 월요일에 주가 바뀐다.
    { Math.floorDiv(it.toLocalDate().toEpochDay() + 3, 7L) },
    { it.year * 12L + it.monthValue },
    { it.year * 4L + (it.monthValue - 1) / 3 },
    { it.year.toLong() },
)
private val MINUTE_UNITS = listOf(1L, 5L, 10L, 30L, 60L, 180L, 1440L).map<Long, (LocalDateTime) -> Long> { minutes ->
    { Math.floorDiv(it.toEpochSecond(ZoneOffset.UTC) / 60, minutes) }
}

private val DATE = DateTimeFormatter.ofPattern("yyyy.M.d")
private val MONTH_DAY = DateTimeFormatter.ofPattern("M/d")
private val MONTH_DAY_TIME = DateTimeFormatter.ofPattern("M/d HH:mm")
private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 날짜 축의 글자. 주, 달, 30분처럼 단위가 바뀌는 봉에만 달고, [gap]보다 촘촘해지지 않는 가장 작은 단위를 고른다.
 * 앞 글자와 해(분봉은 날)가 다르면 해나 날짜까지 적는다.
 */
fun timeLabels(
    bars: List<Bar>,
    visible: IntRange,
    slot: Float,
    gap: Float,
    interval: ChartInterval,
    country: Country,
): List<TimeLabel> {
    if (visible.isEmpty()) return emptyList()
    val start = (visible.first - 1).coerceAtLeast(0)
    val times = (start..visible.last).map { bars[it].localTime(interval, country) }
    val units = if (interval == ChartInterval.DAY) DAY_UNITS else MINUTE_UNITS
    val width = (visible.last - visible.first + 1) * slot
    val boundaries = units.asSequence()
        .map { unit -> (maxOf(visible.first, 1)..visible.last).filter { unit(times[it - start]) != unit(times[it - 1 - start]) } }
        .let { all -> all.find { it.size * gap <= width } ?: all.last() }

    val labels = mutableListOf<TimeLabel>()
    var previous: LocalDateTime? = null
    for (index in boundaries) {
        if (labels.isNotEmpty() && (index - labels.last().index) * slot < gap) continue
        val time = times[index - start]
        val format = when (interval) {
            ChartInterval.DAY -> if (previous?.year == time.year) MONTH_DAY else DATE
            ChartInterval.MINUTE -> if (previous?.toLocalDate() == time.toLocalDate()) CLOCK else MONTH_DAY_TIME
        }
        labels += TimeLabel(index, time.format(format))
        previous = time
    }
    return labels
}
