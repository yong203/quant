package io.github.yong203.quant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.yong203.quant.monitor.DayChart
import io.github.yong203.quant.monitor.Feed
import io.github.yong203.quant.monitor.MarketStatus
import io.github.yong203.quant.monitor.Quote
import io.github.yong203.quant.monitor.RateOrder
import io.github.yong203.quant.monitor.Stock
import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.Holdings
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.delay

/** 줄 높이에서 기준선까지의 비율. */
private const val BASELINE = 0.8f

/** 차트가 칸의 위아래에서 떨어진 거리. */
private val CHART_GAP = 6.dp

/** 종목이 한 줄뿐일 때 칸의 높이. 두 줄부터는 태블릿 화면을 꽉 채울 수 있다. */
private val MAX_HEIGHT = 320.dp

/** 만지지 않아도 자리를 다시 정할 때가 됐는지 보는 간격. */
private val ORDER_CHECK = 1.seconds

/**
 * 시세 화면의 칸 크기. 종목이 많아지면 한 단계씩 작아지고, [SMALL]에도 다 들어가지 않으면 스크롤한다.
 *
 * @property price 가격의 가장 큰 너비. 넘치면 글자를 줄여 이름의 자리를 남긴다.
 * @property rate 등락률의 너비. 자릿수가 바뀌어도 가격의 자리가 그대로다.
 */
enum class QuoteSize(val columns: Int, val rows: Int, val minHeight: Dp, val style: QuoteStyle, val price: Dp, val rate: Dp, val padding: Dp) {
    LARGE(2, 3, 180.dp, QUOTE_LARGE, 240.dp, 160.dp, 16.dp),
    MEDIUM(3, 5, 112.dp, QUOTE_MEDIUM, 176.dp, 110.dp, 12.dp),
    SMALL(4, 6, 96.dp, QUOTE_SMALL, 116.dp, 82.dp, 10.dp);

    val capacity get() = columns * rows

    /**
     * 실제로 쓰는 줄이 [available]을 꽉 채우는 칸의 높이. 단위는 모두 픽셀이고 [gap]은 줄 사이와 위아래의 간격이다.
     * 나머지를 버리므로 [capacity]까지는 줄을 다 더해도 [available]을 넘지 않는다.
     */
    fun cellHeight(count: Int, available: Int, gap: Int, range: IntRange): Int {
        val used = ((count + columns - 1) / columns).coerceIn(1, rows)
        return ((available - (used + 1) * gap) / used).coerceIn(range)
    }

    companion object {
        fun of(count: Int) = entries.find { count <= it.capacity } ?: SMALL
    }
}

/** 보유·관심 종목의 현재가와 등락률, 당일 차트만 등락률이 높은 것부터 모아 보는 화면. */
@Composable
fun QuotesPanel(
    stocks: List<Stock>,
    holdings: Feed<Holdings>,
    quotes: Map<String, Quote>,
    charts: Map<String, DayChart>,
    markets: Map<Country, Feed<MarketStatus>>,
    live: Boolean,
    onOpen: (String) -> Unit,
    onOpenStocks: () -> Unit,
) {
    val held = holdings.value?.items.orEmpty().associateBy { it.symbol }
    val size = QuoteSize.of(stocks.size)
    val grid = rememberLazyGridState()
    var touched by remember { mutableStateOf(false) }
    val shown = arrangedByRate(stocks, quotes, held = touched || grid.isScrollInProgress)
    DisposableEffect(shown.map { it.symbol }) {
        grid.keepScroll()
        onDispose {}
    }
    Column(Modifier.fillMaxSize()) {
        HoldingsError(holdings)
        if (stocks.isEmpty()) EmptyGrid(onOpenStocks)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val height = with(LocalDensity.current) {
                val range = size.minHeight.roundToPx()..MAX_HEIGHT.roundToPx()
                size.cellHeight(stocks.size, constraints.maxHeight, CARD_GAP.roundToPx(), range).toDp()
            }
            StockGrid(shown, grid, size.columns, height, Modifier.onTouch { touched = it }) { stock, modifier ->
                QuoteCell(
                    stock = stock,
                    item = held[stock.symbol],
                    itemFresh = holdings.fresh,
                    quote = quotes[stock.symbol],
                    chart = charts[stock.symbol],
                    live = live,
                    market = markets[stock.country] ?: Feed(),
                    size = size,
                    modifier = modifier.clip(MaterialTheme.shapes.small).clickable { onOpen(stock.symbol) },
                )
            }
        }
    }
}

@Composable
private fun arrangedByRate(stocks: List<Stock>, quotes: Map<String, Quote>, held: Boolean): List<Stock> {
    val order = remember { RateOrder() }
    val start = remember { TimeSource.Monotonic.markNow() }
    val now by produceState(Duration.ZERO) {
        while (true) {
            delay(ORDER_CHECK)
            value = start.elapsedNow()
        }
    }
    return remember(stocks, quotes, held, now) { order.arrange(stocks, quotes.mapValues { it.value.changeRate }, now, held) }
}

/** 손가락이 닿아 있는 동안을 알린다. 안의 단추와 스크롤에는 영향이 없다. */
private fun Modifier.onTouch(change: (Boolean) -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        change(true)
        try {
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
            } while (event.changes.any { it.pressed })
        } finally {
            change(false)
        }
    }
}

@Composable
private fun QuoteCell(
    stock: Stock,
    item: Holdings.Item?,
    itemFresh: Boolean,
    quote: Quote?,
    chart: DayChart?,
    live: Boolean,
    market: Feed<MarketStatus>,
    size: QuoteSize,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val style = size.style
    // 실시간 시세가 아직 없으면 보유 조회에 담긴 현재가를 쓴다.
    val price = quote?.price ?: item?.lastPrice
    val fresh = if (quote != null) live && quote.realtime else itemFresh
    Column(
        // 자리를 옮기는 칸이 다른 칸 위를 지나가도 글자가 겹쳐 보이지 않게 바탕을 칠한다.
        modifier.fillMaxWidth().background(colors.surface).border(1.dp, colors.outlineVariant, MaterialTheme.shapes.small)
            .padding(horizontal = size.padding, vertical = CHART_GAP),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                FittedText(stock.name, style.name, Modifier.fillMaxWidth())
                Row(Modifier.fixedLine(style.detail), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Text(stock.symbol, style = style.detail, color = colors.onSurfaceVariant, maxLines = 1)
                    Box(Modifier.dimmedUnless(market.fresh)) {
                        // 가장 작은 칸에는 글자가 들어가지 않는다. 장의 이름은 상단에 있다.
                        if (size == QuoteSize.SMALL) MarketDot(market.value) else MarketLabel(market.value, style.detail, quiet = true)
                    }
                }
            }
            // 등락률의 너비를 고정해 모든 칸에서 가격의 오른쪽 끝이 같은 자리에 온다.
            Row(Modifier.dimmedUnless(fresh)) {
                FittedText(
                    price?.let { formatPrice(it, stock.country) } ?: "–",
                    style.price,
                    Modifier.widthIn(max = size.price),
                    TextAlign.End,
                )
                Text(
                    quote?.changeRate?.let(::formatRate) ?: "–",
                    Modifier.width(size.rate).fixedLine(style.rate),
                    color = signColor(quote?.changeRate),
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    style = style.rate,
                )
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f).padding(top = CHART_GAP)) {
            // 받지 못했거나 시세와 다른 거래일의 봉이면 자리를 비워 둔다.
            if (quote != null && chart != null && chart.confirmed != null && chart.day == quote.day) {
                Sparkline(
                    bars = remember(chart, quote.time) { chart.barsUntil(quote.time) },
                    price = quote.price.toDouble(),
                    base = quote.previousClose?.toDouble(),
                    color = signColor(quote.changeRate),
                    baseColor = colors.outline,
                    modifier = Modifier.fillMaxSize().dimmedUnless(fresh && chart.fresh),
                )
            }
            if (quote?.realtime == false) Text("실시간 아님", style = style.detail, color = colors.error, maxLines = 1)
        }
    }
}

/** 한글이 섞이면 줄이 높아지므로, 옆 칸과 글자가 나란하도록 줄의 높이와 기준선을 고정한다. */
private fun Modifier.fixedLine(style: TextStyle) = layout { measurable, constraints ->
    val height = style.lineHeight.roundToPx()
    val text = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    layout(text.width, height) { text.place(0, (height * BASELINE).roundToInt() - text[FirstBaseline]) }
}

/** 한 줄에 들어가지 않을 만큼 길 때만 조금 줄인다. */
@Composable
private fun FittedText(text: String, style: TextStyle, modifier: Modifier, align: TextAlign? = null) = Text(
    text,
    modifier.fixedLine(style),
    autoSize = TextAutoSize.StepBased(style.fontSize * 0.75f, style.fontSize, 0.5.sp),
    textAlign = align,
    overflow = TextOverflow.Ellipsis,
    maxLines = 1,
    style = style,
)
