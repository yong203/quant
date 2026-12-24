package io.github.yong203.quant.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.times
import io.github.yong203.quant.monitor.CardOrder
import io.github.yong203.quant.monitor.Feed
import io.github.yong203.quant.monitor.MarketStatus
import io.github.yong203.quant.monitor.Quote
import io.github.yong203.quant.monitor.Stock
import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.Holdings
import kotlin.math.roundToInt

/** 줄 높이에서 기준선까지의 비율. */
private const val BASELINE = 0.8f

/**
 * 시세 화면의 칸 크기. 종목이 많아지면 한 단계씩 작아지고, [SMALL]에도 다 들어가지 않으면 스크롤한다.
 *
 * @property rate 등락률의 너비. 자릿수가 바뀌어도 가격의 자리가 그대로다.
 */
enum class QuoteSize(val columns: Int, val rows: Int, val minHeight: Dp, val style: QuoteStyle, val rate: Dp, val padding: Dp) {
    LARGE(2, 3, 160.dp, QUOTE_LARGE, 200.dp, 20.dp),
    MEDIUM(3, 5, 104.dp, QUOTE_MEDIUM, 128.dp, 14.dp),
    SMALL(4, 8, 72.dp, QUOTE_SMALL, 92.dp, 12.dp);

    val capacity get() = columns * rows

    companion object {
        fun of(count: Int) = entries.find { count <= it.capacity } ?: SMALL
    }
}

/** 보유·관심 종목의 현재가와 등락률만 크게 모아 보는 화면. */
@Composable
fun QuotesPanel(
    stocks: List<Stock>,
    order: CardOrder,
    onOrderChange: (CardOrder) -> Unit,
    holdings: Feed<Holdings>,
    quotes: Map<String, Quote>,
    markets: Map<Country, Feed<MarketStatus>>,
    live: Boolean,
    onOpen: (String) -> Unit,
    onOpenStocks: () -> Unit,
) {
    val held = holdings.value?.items.orEmpty().associateBy { it.symbol }
    val size = QuoteSize.of(stocks.size)
    Column(Modifier.fillMaxSize()) {
        HoldingsError(holdings)
        if (stocks.isEmpty()) EmptyGrid(onOpenStocks)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val height = ((maxHeight - (size.rows + 1) * CARD_GAP) / size.rows).coerceAtLeast(size.minHeight)
            StockGrid(stocks, order, onOrderChange, size.columns, height) { stock, modifier ->
                QuoteCell(
                    stock = stock,
                    item = held[stock.symbol],
                    itemFresh = holdings.fresh,
                    quote = quotes[stock.symbol],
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
private fun QuoteCell(
    stock: Stock,
    item: Holdings.Item?,
    itemFresh: Boolean,
    quote: Quote?,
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
        modifier.fillMaxWidth().border(1.dp, colors.outlineVariant, MaterialTheme.shapes.small).padding(horizontal = size.padding),
        verticalArrangement = Arrangement.SpaceEvenly,
    ) {
        Column {
            FittedText(stock.name, style.name, Modifier.fillMaxWidth())
            Row(Modifier.fixedLine(style.detail), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text(stock.symbol, style = style.detail, color = colors.onSurfaceVariant)
                Box(Modifier.dimmedUnless(market.fresh)) { MarketLabel(market.value, style.detail, quiet = true) }
                if (quote?.realtime == false) Text("실시간 아님", style = style.detail, color = colors.error, maxLines = 1)
            }
        }
        // 가격과 등락률의 오른쪽 끝을 고정해 모든 칸에서 같은 자리에 둔다.
        Row(Modifier.dimmedUnless(fresh)) {
            FittedText(
                price?.let { formatPrice(it, stock.country) } ?: "–",
                style.price,
                Modifier.weight(1f),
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
