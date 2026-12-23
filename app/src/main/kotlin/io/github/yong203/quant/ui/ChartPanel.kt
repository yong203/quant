package io.github.yong203.quant.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.yong203.quant.monitor.Bar
import io.github.yong203.quant.monitor.Chart
import io.github.yong203.quant.monitor.ChartInterval
import io.github.yong203.quant.monitor.ChartState
import io.github.yong203.quant.monitor.ChartTarget
import io.github.yong203.quant.monitor.Quote
import io.github.yong203.quant.monitor.Stock
import io.github.yong203.quant.monitor.localTime
import io.github.yong203.quant.monitor.positionOf
import io.github.yong203.quant.toss.Country
import java.math.BigDecimal
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** "원"과 "$"는 글자 높이가 달라, 종목을 바꿔도 차트가 움직이지 않게 고정한다. */
private val HEADER = 64.dp
private val PRICE_AXIS = 84.dp
private val TIME_AXIS = 24.dp
private val LABEL_GAP = 96.dp
private val PRICE_GAP = 40.dp
private const val MAX_PRICE_TICKS = 8
private val SLOT = 8.dp
private val MIN_SLOT = 2.dp
private val MAX_SLOT = 40.dp
private const val VOLUME_SHARE = 0.2f
private const val BODY_SHARE = 0.7f

/** 왼쪽 끝까지 이만큼 남으면 과거 봉을 미리 받는다. */
private const val PRELOAD_BARS = 100

private val GRID = Color(0x12FFFFFF)
private val CURRENT_LINE = Color(0x66FFFFFF)
private val CROSSHAIR = Color(0xAAFFFFFF)
private const val VOLUME_ALPHA = 0.4f
private val DAY_TITLE = DateTimeFormatter.ofPattern("yyyy.MM.dd")
private val MINUTE_TITLE = DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm")

@Composable
fun ChartPanel(
    chart: Chart,
    stock: Stock,
    quote: Quote?,
    live: Boolean,
    interval: ChartInterval,
    onIntervalChange: (ChartInterval) -> Unit,
) {
    val target = ChartTarget(stock.symbol, stock.country, interval)
    val latest by chart.state.collectAsState()
    // 고른 직후에는 아직 이전 종목의 봉이 남아 있으므로 그리지 않는다.
    val state = latest.takeIf { it.target == target } ?: ChartState(target)
    var pressed by remember(target) { mutableStateOf<Long?>(null) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).height(HEADER),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StockPrice(stock, quote, live, Modifier.weight(1f))
            val shown = pressed?.let { key -> state.bars.getOrNull(state.bars.positionOf(key)) } ?: state.bars.lastOrNull()
            shown?.let { BarDetail(it, target) }
            Row {
                for (choice in ChartInterval.entries) {
                    Choice(choice.title, choice == interval) { onIntervalChange(choice) }
                }
            }
        }
        ChartNotice(state)
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            when {
                state.bars.isNotEmpty() -> CandleCanvas(state, target, pressed, { pressed = it }, chart::loadOlder)
                state.loaded -> Text("봉이 없습니다. 아직 거래되지 않은 종목일 수 있습니다.", color = quiet)
                state.error == null -> Text("차트를 불러오는 중…", color = quiet)
            }
        }
    }
}

@Composable
private fun StockPrice(stock: Stock, quote: Quote?, live: Boolean, modifier: Modifier) {
    Column(modifier) {
        Text(
            "${stock.name}  ${stock.symbol}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.dimmedUnless(live && quote?.realtime == true), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val price = quote?.let { formatPrice(it.price, stock.country) } ?: "–"
            Text(price, Modifier.alignByBaseline(), style = MaterialTheme.typography.headlineLarge, maxLines = 1)
            quote?.changeRate?.let {
                Text(
                    formatRate(it),
                    Modifier.alignByBaseline(),
                    style = MaterialTheme.typography.headlineSmall,
                    color = signColor(it),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ChartNotice(state: ChartState) {
    val error = state.error
    val olderError = state.olderError
    val text = when {
        error != null -> (if (state.loaded) "차트 갱신이 멈췄습니다. " else "차트를 받지 못했습니다. ") + errorMessage(error)
        olderError != null -> "과거 봉을 받지 못했습니다. " + errorMessage(olderError)
        state.loaded && !state.fresh -> "차트 갱신이 멈췄습니다."
        else -> return
    }
    Text(text, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun BarDetail(bar: Bar, target: ChartTarget) {
    val price = { value: BigDecimal -> formatPrice(value, target.country) }
    val time = bar.localTime(target.interval, target.country)
    val title = when (target.interval) {
        ChartInterval.DAY -> time.format(DAY_TITLE)
        ChartInterval.MINUTE -> time.format(MINUTE_TITLE) + if (target.country == Country.US) " 현지" else ""
    }
    val style = MaterialTheme.typography.labelMedium
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(horizontalAlignment = Alignment.End) {
        Text("$title  거래량 ${bar.volume?.let(::formatVolume) ?: "–"}", style = style, color = quiet)
        val values = listOf("시" to bar.open, "고" to bar.high, "저" to bar.low, "종" to bar.close)
        Text(
            buildAnnotatedString {
                values.forEachIndexed { index, (label, value) ->
                    if (index > 0) append("  ")
                    withStyle(SpanStyle(color = quiet)) { append("$label ") }
                    append(price(value))
                }
            },
            style = style,
        )
    }
}

@Composable
private fun CandleCanvas(
    state: ChartState,
    target: ChartTarget,
    pressed: Long?,
    onPress: (Long?) -> Unit,
    onLoadOlder: () -> Unit,
) {
    val density = LocalDensity.current
    val slots = with(density) { MIN_SLOT.toPx()..MAX_SLOT.toPx() }
    val axisWidth = with(density) { PRICE_AXIS.toPx() }
    var viewport by remember(target) { mutableStateOf(Viewport(with(density) { SLOT.toPx() })) }
    var plotWidth by remember { mutableFloatStateOf(0f) }
    val current by rememberUpdatedState(state)
    val press by rememberUpdatedState(onPress)
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val labelStyle = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val tag = PriceTag(MaterialTheme.colorScheme.onSurface, labelStyle.copy(color = MaterialTheme.colorScheme.surface))

    LaunchedEffect(target) {
        snapshotFlow {
            val near = plotWidth > 0 && viewport.visible(current.bars, plotWidth).first < PRELOAD_BARS
            current.older.takeIf { near }
        }.collect { cursor -> if (cursor != null) onLoadOlder() }
    }

    // viewport는 그릴 때만 읽으므로 확대와 이동은 화면을 다시 구성하지 않고 다시 그리기만 한다.
    Canvas(
        Modifier
            .fillMaxSize()
            .dimmedUnless(state.fresh)
            .onSizeChanged { plotWidth = (it.width - axisWidth).coerceAtLeast(0f) }
            .pointerInput(target) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val bars = current.bars
                    viewport = viewport.zoom(zoom, centroid.x, bars, plotWidth, slots).pan(pan.x, bars, plotWidth)
                }
            }
            // 안쪽에서 먼저 받아 소비하므로 길게 누른 뒤의 움직임은 차트를 옮기지 않는다.
            .pointerInput(target) {
                fun pressAt(x: Float) =
                    press(viewport.indexAt(x, current.bars, plotWidth)?.let { current.bars[it].key })
                detectDragGesturesAfterLongPress(
                    onDragStart = { pressAt(it.x) },
                    onDrag = { change, _ -> pressAt(change.position.x) },
                    onDragEnd = { press(null) },
                    onDragCancel = { press(null) },
                )
            },
    ) {
        if (plotWidth > 0) drawChart(state.bars, viewport, plotWidth, target, pressed, measurer, labelStyle, tag)
    }
}

/** 축에 붙이는 현재가 표시의 모양. */
private class PriceTag(val background: Color, val text: TextStyle)

private fun DrawScope.drawChart(
    bars: List<Bar>,
    viewport: Viewport,
    width: Float,
    target: ChartTarget,
    pressed: Long?,
    measurer: TextMeasurer,
    labelStyle: TextStyle,
    tag: PriceTag,
) {
    val visible = viewport.visible(bars, width)
    if (visible.isEmpty()) return
    val shown = bars.subList(visible.first, visible.last + 1)
    val plotHeight = size.height - TIME_AXIS.toPx()
    val volumeHeight = plotHeight * VOLUME_SHARE
    val priceHeight = plotHeight - volumeHeight
    val prices = VerticalScale.ofPrices(shown, 0f, priceHeight)

    // 과거로 옮겨 현재가가 보이는 가격 범위를 벗어나면 표시하지 않는다.
    val current = measurer.measure(formatPrice(bars.last().close, target.country), tag.text, maxLines = 1)
    val currentHeight = current.size.height + 4.dp.toPx()
    val currentY = prices.y(bars.last().close.toDouble()).takeIf { it in 0f..priceHeight }

    val minStep = if (target.country == Country.KR) BigDecimal.ONE else BigDecimal("0.0001")
    val maxTicks = (priceHeight / PRICE_GAP.toPx()).toInt().coerceAtMost(MAX_PRICE_TICKS)
    for (tick in priceTicks(prices.min, prices.max, maxTicks, minStep)) {
        val y = prices.y(tick.toDouble())
        drawLine(GRID, Offset(0f, y), Offset(width, y))
        if (currentY != null && abs(y - currentY) < currentHeight) continue
        val label = measurer.measure(formatPrice(tick, target.country), labelStyle, maxLines = 1)
        val top = (y - label.size.height / 2).coerceIn(0f, plotHeight - label.size.height)
        drawText(label, topLeft = Offset(width + 8.dp.toPx(), top))
    }
    for (label in timeLabels(bars, visible, viewport.slot, LABEL_GAP.toPx(), target.interval, target.country)) {
        val x = viewport.x(label.index, bars, width)
        drawLine(GRID, Offset(x, 0f), Offset(x, plotHeight))
        val text = measurer.measure(label.text, labelStyle, maxLines = 1)
        val left = (x - text.size.width / 2).coerceIn(0f, (width - text.size.width).coerceAtLeast(0f))
        drawText(text, topLeft = Offset(left, plotHeight + 4.dp.toPx()))
    }

    clipRect(right = width, bottom = plotHeight) {
        val maxVolume = shown.maxOf { it.volume?.toDouble() ?: 0.0 }
        val body = (viewport.slot * BODY_SHARE).coerceAtLeast(1f)
        for (index in visible) {
            val bar = bars[index]
            val x = viewport.x(index, bars, width)
            val color = signColor(bar.close - bar.open)
            drawLine(color, Offset(x, prices.y(bar.high.toDouble())), Offset(x, prices.y(bar.low.toDouble())), 1.dp.toPx())
            val open = prices.y(bar.open.toDouble())
            val close = prices.y(bar.close.toDouble())
            // 시가와 종가가 같아도 선으로 보이게 한다.
            drawRect(color, Offset(x - body / 2, minOf(open, close)), Size(body, abs(open - close).coerceAtLeast(1.dp.toPx())))
            if (bar.volume != null && maxVolume > 0) {
                val height = (bar.volume.toDouble() / maxVolume * volumeHeight * 0.9).toFloat()
                drawRect(color.copy(alpha = VOLUME_ALPHA), Offset(x - body / 2, plotHeight - height), Size(body, height))
            }
        }
        currentY?.let {
            val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
            drawLine(CURRENT_LINE, Offset(0f, it), Offset(width, it), 1.dp.toPx(), pathEffect = dash)
        }
        pressed?.let { key -> bars.positionOf(key).takeIf { it in visible } }?.let { index ->
            val x = viewport.x(index, bars, width)
            val y = prices.y(bars[index].close.toDouble())
            drawLine(CROSSHAIR, Offset(x, 0f), Offset(x, plotHeight))
            drawLine(CROSSHAIR, Offset(0f, y), Offset(width, y))
        }
    }
    currentY?.let {
        val top = (it - currentHeight / 2).coerceIn(0f, plotHeight - currentHeight)
        drawRect(tag.background, Offset(width, top), Size(current.size.width + 16.dp.toPx(), currentHeight))
        drawText(current, topLeft = Offset(width + 8.dp.toPx(), top + 2.dp.toPx()))
    }
}
