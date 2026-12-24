package io.github.yong203.quant.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import io.github.yong203.quant.monitor.Bar
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sign

private val LINE_WIDTH = 2.5.dp
private val DOT_RADIUS = 4.5.dp
private val POINT_SPACING = 14.dp
private const val FILL_ALPHA = 0.4f

/** 전 거래일 종가가 멀어도 그날의 움직임이 쓰는 높이의 비율. */
private const val DAY_SHARE = 0.7

/** 높이에 담을 가장 작은 움직임. 아주 싼 종목이 아니면 한 호가는 가격의 0.25% 이하라 두 호가라도 높이의 절반을 넘지 않는다. */
private const val MIN_SPAN = 0.01

/** @property time 분 단위의 시각. */
data class LinePoint(val time: Double, val price: Double)

/** 점의 간격(분). 촘촘한 것부터 고른다. */
private val STEPS = listOf(1, 2, 3, 5, 10, 15, 20, 30, 60, 120)

/**
 * 봉을 [maxCount]개 안팎의 점으로 줄인다. 첫 체결가, 그날의 최고가와 최저가, 현재가 [price]는 늘 남기고,
 * 그 사이는 일정한 간격마다 마지막 종가를 쓴다. 간격의 경계는 시각에 고정해 새 봉이 생겨도 지난 점이 움직이지 않는다.
 */
fun linePoints(bars: List<Bar>, price: Double, maxCount: Int): List<LinePoint> {
    if (bars.isEmpty()) return emptyList()
    val first = bars.first()
    val last = bars.last()
    val high = bars.maxBy { it.high }
    val low = bars.minBy { it.low }
    // 한 봉에 둘 다 있으면 오른 봉은 저가가, 내린 봉은 고가가 먼저 나온 것으로 그린다.
    val lowFirst = low.close >= low.open
    val kept = listOf(
        LinePoint(first.key - 1.0, first.open.toDouble()),
        LinePoint(high.key - if (lowFirst) 0.4 else 0.6, high.high.toDouble()),
        LinePoint(low.key - if (lowFirst) 0.6 else 0.4, low.low.toDouble()),
        LinePoint(last.key.toDouble(), price),
    )
    val minutes = last.key - first.key + 1
    val step = STEPS.find { minutes <= it.toLong() * maxCount } ?: ceil(minutes.toDouble() / maxCount).toInt()
    val regular = bars.groupBy { Math.floorDiv(it.key - 1, step.toLong()) }.values
        .map { LinePoint(it.last().key.toDouble(), it.last().close.toDouble()) }
        // 남길 점에 바짝 붙으면 선이 꺾여 보인다.
        .filter { point -> kept.none { abs(it.time - point.time) < step * 0.75 } }
    return (kept + regular).sortedBy { it.time }
}

/**
 * 점마다의 기울기. 이 기울기로 이은 3차 곡선은 두 점 사이에서 두 점의 값을 넘지 않는다(Fritsch–Carlson).
 * [xs]는 늘어나는 순서다.
 */
fun monotoneSlopes(xs: FloatArray, ys: FloatArray): FloatArray {
    val slopes = FloatArray(xs.size)
    if (xs.size < 2) return slopes
    val secants = FloatArray(xs.size - 1) { (ys[it + 1] - ys[it]) / (xs[it + 1] - xs[it]) }
    for (i in 1 until xs.lastIndex) {
        val before = secants[i - 1]
        val after = secants[i]
        val left = xs[i] - xs[i - 1]
        val right = xs[i + 1] - xs[i]
        val mean = (before * right + after * left) / (left + right)
        slopes[i] = (sign(before) + sign(after)) * min(min(abs(before), abs(after)), abs(mean) / 2)
    }
    slopes[0] = if (xs.size == 2) secants[0] else (3 * secants.first() - slopes[1]) / 2
    slopes[xs.lastIndex] = if (xs.size == 2) secants[0] else (3 * secants.last() - slopes[xs.lastIndex - 1]) / 2
    return slopes
}

/**
 * 그날의 움직임이 높이의 [DAY_SHARE] 이상을 쓰는 세로 범위. [base]가 그보다 멀면 범위 밖에 있다.
 * 움직임이 가격의 [MIN_SPAN]보다 작으면 그만큼 움직인 것으로 보고 넓혀, 한두 호가의 변화를 부풀리지 않는다.
 */
fun lineScale(points: List<LinePoint>, base: Double?, top: Float, height: Float): VerticalScale {
    var low = points.minOf { it.price }
    var high = points.maxOf { it.price }
    fun below() = if (base == null) 0.0 else (low - base).coerceAtLeast(0.0)
    fun above() = if (base == null) 0.0 else (base - high).coerceAtLeast(0.0)
    // 넓힐 때는 기준 가격 쪽으로 먼저 넓히고, 남으면 위아래로 고르게 나눈다.
    val spare = ((base ?: points.last().price) * MIN_SPAN - (high - low)).coerceAtLeast(0.0)
    val down = minOf(spare, below())
    val up = minOf(spare, above())
    val rest = (spare - down - up) / 2
    low -= down + rest
    high += up + rest
    val margin = (high - low) * (1 / DAY_SHARE - 1)
    return VerticalScale(low - minOf(margin, below()), high + minOf(margin, above()), top, height)
}

/**
 * 당일 가격의 흐름. 점선은 [base]이고, 선과 점선 사이를 선에서 멀어질수록 옅게 채운다.
 *
 * @param price 오른쪽 끝에 점으로 찍을 현재가.
 * @param base 전 거래일 종가. 모르면 점선과 채움을 그리지 않는다.
 */
@Composable
fun Sparkline(bars: List<Bar>, price: Double, base: Double?, color: Color, baseColor: Color, modifier: Modifier) = Spacer(
    modifier.drawWithCache {
        val dot = DOT_RADIUS.toPx()
        val width = size.width - dot
        val points = linePoints(bars, price, (width / POINT_SPACING.toPx()).toInt().coerceAtLeast(2))
        if (points.isEmpty() || width <= 0 || size.height <= 2 * dot) return@drawWithCache onDrawBehind {}
        val scale = lineScale(points, base, dot, size.height - 2 * dot)
        val start = points.first().time
        val span = points.last().time - start
        val xs = FloatArray(points.size) { ((points[it].time - start) / span * width).toFloat() }
        val ys = FloatArray(points.size) { scale.y(points[it].price) }
        val line = Path().apply { smooth(xs, ys) }
        // 범위를 벗어난 기준 가격은 가장자리에 붙인다. 선은 그쪽 가장자리에서 떨어져 있어 넘나드는 것처럼 보이지 않는다.
        val baseY = base?.let { scale.y(it.coerceIn(scale.min, scale.max)) }
        val area = baseY?.let {
            Path().apply {
                addPath(line)
                lineTo(xs.last(), it)
                lineTo(xs.first(), it)
                close()
            }
        }
        val fill = baseY?.let { fadingTo(it, ys.min(), ys.max(), color) }
        val stroke = Stroke(LINE_WIDTH.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val dashes = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
        onDrawBehind {
            if (area != null && fill != null) drawPath(area, fill)
            if (baseY != null) {
                drawLine(baseColor, Offset(0f, baseY), Offset(size.width, baseY), 1.dp.toPx(), pathEffect = dashes)
            }
            drawPath(line, color, style = stroke)
            drawCircle(color, dot, Offset(xs.last(), ys.last()))
        }
    },
)

private fun Path.smooth(xs: FloatArray, ys: FloatArray) {
    val slopes = monotoneSlopes(xs, ys)
    moveTo(xs[0], ys[0])
    for (i in 1..xs.lastIndex) {
        val third = (xs[i] - xs[i - 1]) / 3
        cubicTo(
            xs[i - 1] + third, ys[i - 1] + slopes[i - 1] * third,
            xs[i] - third, ys[i] - slopes[i] * third,
            xs[i], ys[i],
        )
    }
}

/** 점선 [baseY]에서 투명하고 위아래로 멀어질수록 진해진다. */
private fun fadingTo(baseY: Float, top: Float, bottom: Float, color: Color): Brush {
    val from = min(top, baseY)
    val to = maxOf(bottom, baseY)
    val reach = maxOf(baseY - from, to - baseY).coerceAtLeast(1f)
    val strong = color.copy(alpha = FILL_ALPHA)
    val none = color.copy(alpha = 0f)
    return Brush.verticalGradient(listOf(strong, none, strong), startY = baseY - reach, endY = baseY + reach)
}
