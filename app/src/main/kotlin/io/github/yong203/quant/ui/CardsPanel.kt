package io.github.yong203.quant.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.yong203.quant.monitor.CardOrder
import io.github.yong203.quant.monitor.CardView
import io.github.yong203.quant.monitor.DEFAULT_PERIODS
import io.github.yong203.quant.monitor.Feed
import io.github.yong203.quant.monitor.Gauge
import io.github.yong203.quant.monitor.Gauges
import io.github.yong203.quant.monitor.History
import io.github.yong203.quant.monitor.MarketStatus
import io.github.yong203.quant.monitor.Measure
import io.github.yong203.quant.monitor.PERIODS
import io.github.yong203.quant.monitor.Quote
import io.github.yong203.quant.monitor.Stock
import io.github.yong203.quant.monitor.gauges
import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.Holdings
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

val CARD_GAP = 4.dp

/** 이보다 낮으면 계기판을 읽기 어려워 두 줄을 맞추지 않고 스크롤한다. */
private val MIN_CARD_HEIGHT = 280.dp
private val PERIOD_WIDTH = 32.dp

/** 한글이 섞이면 줄이 높아지므로, 카드와 열마다 계기판의 위치가 같도록 고정한다. */
private val CARD_PADDING = 4.dp
private val SUMMARY_HEIGHT = 62.dp
private val PROFIT_HEIGHT = 16.dp
private val TITLE_HEIGHT = 18.dp
private val VALUE_HEIGHT = 16.dp

/** 세 글자 제목에 날짜가 붙은 열의 너비와, 제목이 한 글자 길 때마다 넓힐 너비. 남는 자리는 이 비율로 나눈다. */
private const val COLUMN_WEIGHT = 69f
private const val LETTER_WEIGHT = 10.5f

private const val ZONE_GAP_DEGREES = 1.5f
private val ARC_WIDTH = 9.dp
private val NEEDLE_WIDTH = 2.dp

/** 제목 아래에 비교한 값을 보이는 항목인지. 가격과 거래량은 비율이 아니라 보이지 않는다. */
private val Measure.hasValue get() = this != Measure.PRICE && this != Measure.VOLUME
private val CardView.showsValues get() = measures.any { it.hasValue }

/** 계기판이 없는 카드의 높이. 손익이 있는 카드가 하나도 없으면 그 줄을 비워 두지 않는다. */
private fun summaryCardHeight(hasProfit: Boolean): Dp =
    CARD_PADDING * 2 + SUMMARY_HEIGHT - if (hasProfit) 0.dp else PROFIT_HEIGHT

/** 처음 구성의 높이 [full]에서 기간의 수와 제목 아래 값의 유무만큼 높이거나 낮춘다. 계기판 하나의 높이는 그대로다. */
private fun cardHeight(full: Dp, view: CardView): Dp {
    val header = CARD_PADDING * 2 + SUMMARY_HEIGHT + TITLE_HEIGHT + VALUE_HEIGHT
    val period = (full - header) / DEFAULT_PERIODS.size
    val unused = if (view.showsValues) 0.dp else VALUE_HEIGHT
    return full + period * (view.periods.size - DEFAULT_PERIODS.size) - unused
}

/** 보유·관심 종목을 한눈에 보는 카드 격자. */
@Composable
fun CardsPanel(
    stocks: List<Stock>,
    order: CardOrder,
    onOrderChange: (CardOrder) -> Unit,
    holdings: Feed<Holdings>,
    quotes: Map<String, Quote>,
    histories: Map<String, History>,
    markets: Map<Country, Feed<MarketStatus>>,
    today: Map<Country, LocalDate?>,
    live: Boolean,
    view: CardView,
    onOpen: (String) -> Unit,
    onAdd: () -> Unit,
) {
    val grid = rememberLazyGridState()
    val drag = rememberCardDrag(grid)
    val held = holdings.value?.items.orEmpty().associateBy { it.symbol }
    val shown = drag.arrange(stocks, order, onOrderChange)
    LaunchedEffect(order) { drag.onSaved() }
    Column(Modifier.fillMaxSize()) {
        holdings.error?.let {
            Text(
                "보유 주식을 받지 못했습니다. " + errorMessage(it),
                Modifier.padding(16.dp, 8.dp),
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (stocks.isEmpty()) {
            Message("보유 종목이나 관심 종목이 여기에 보입니다.")
            Box(Modifier.padding(horizontal = 16.dp)) { PrimaryButton("종목 추가", onAdd) }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val height = if (view.hasGauges) {
                cardHeight(((maxHeight - CARD_GAP * 3) / 2).coerceAtLeast(MIN_CARD_HEIGHT), view)
            } else {
                summaryCardHeight(hasProfit = stocks.any { it.symbol in held })
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(view.cardsPerRow),
                modifier = Modifier.fillMaxSize().cardDrag(drag),
                state = grid,
                contentPadding = PaddingValues(CARD_GAP),
                horizontalArrangement = Arrangement.spacedBy(CARD_GAP),
                verticalArrangement = Arrangement.spacedBy(CARD_GAP),
            ) {
                items(shown, key = { it.symbol }) { stock ->
                    val lifted = drag.isLifted(stock.symbol)
                    StockCard(
                        stock = stock,
                        item = held[stock.symbol],
                        itemFresh = holdings.fresh,
                        quote = quotes[stock.symbol],
                        live = live,
                        history = histories[stock.symbol] ?: History(),
                        market = markets[stock.country] ?: Feed(),
                        today = today[stock.country],
                        view = view,
                        onClick = { onOpen(stock.symbol) },
                        modifier = if (lifted) {
                            Modifier
                                .zIndex(1f)
                                .graphicsLayer {
                                    val offset = drag.offset(stock.symbol)
                                    translationX = offset.x
                                    translationY = offset.y
                                }
                                .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small)
                                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
                        } else {
                            Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                        }.height(height),
                    )
                }
            }
        }
    }
}

@Composable
private fun StockCard(
    stock: Stock,
    item: Holdings.Item?,
    itemFresh: Boolean,
    quote: Quote?,
    live: Boolean,
    history: History,
    market: Feed<MarketStatus>,
    today: LocalDate?,
    view: CardView,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    // 국내에만 있는 항목은 미국 종목에 열을 만들지 않는다.
    val measures = remember(view, stock.country) { view.measures.filter { it.covers(stock.country) } }
    val gauges = remember(history, quote?.price, quote?.day, today, measures) {
        gauges(history, quote?.price, quote?.day, today, measures)
    }
    CardContent(
        stock = stock,
        item = item,
        itemFresh = itemFresh,
        quote = quote,
        live = live,
        market = market,
        gauges = gauges,
        isFresh = history::isFresh,
        hasFailed = history::hasFailed,
        view = view,
        status = {
            val records = measures.flatMap { it.sources }.distinct().map { history[it] }
            when {
                !view.hasGauges || measures.isEmpty() -> {}
                measures.all(history::hasFailed) -> SmallText("지표를 받지 못함", MaterialTheme.colorScheme.error)
                measures.any(history::hasFailed) -> SmallText("일부 지표를 받지 못함", MaterialTheme.colorScheme.error)
                records.any { it.value == null } -> Label("지표를 불러오는 중…")
                records.any { it.value?.older != null } && view.periods.last() > DEFAULT_PERIODS.last() ->
                    Label("긴 기간을 불러오는 중…")
                Measure.VOLUME in view.measures -> Label(
                    gauges.volumeRate?.let { "오늘 거래량 20일 평균의 ${formatShare(it)}" }.orEmpty(),
                    Modifier.dimmedUnless(history.isFresh(Measure.VOLUME)),
                )
            }
        },
        modifier = modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = onClick),
    )
}

/**
 * 카드의 모양. 안내서의 예시도 이것으로 그린다.
 *
 * @param isFresh 그 항목을 계속 갱신하고 있는지.
 * @param hasFailed 그 항목을 받지 못했는지. 제목을 노랑으로 보인다.
 * @param status 손익 옆의 한 줄.
 */
@Composable
fun CardContent(
    stock: Stock,
    item: Holdings.Item?,
    itemFresh: Boolean,
    quote: Quote?,
    live: Boolean,
    market: Feed<MarketStatus>,
    gauges: Gauges,
    isFresh: (Measure) -> Boolean,
    hasFailed: (Measure) -> Boolean,
    view: CardView,
    status: @Composable () -> Unit,
    modifier: Modifier,
) {
    val priceFresh = live && quote?.realtime == true
    Column(
        modifier
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
            .padding(12.dp, CARD_PADDING),
    ) {
        Column(Modifier.height(SUMMARY_HEIGHT)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StockName(stock.name, Modifier.weight(1f))
                when {
                    quote != null -> PriceText(quote, stock.country, live)
                    // 실시간 시세가 아직 없으면 보유 조회에 담긴 현재가를 쓴다.
                    item != null -> PriceText(item.lastPrice, stock.country, itemFresh)
                    else -> Text("–")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(stock.symbol)
                Box(Modifier.dimmedUnless(market.fresh)) { MarketLabel(market.value, MaterialTheme.typography.labelMedium) }
                if (quote?.realtime == false) NotRealtime()
                RateText(quote?.changeRate, Modifier.weight(1f).dimmedUnless(priceFresh), TextAlign.End)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (item != null) Profit(item, stock.country, Modifier.weight(1f).dimmedUnless(itemFresh))
                status()
            }
        }
        if (view.hasGauges) Row(Modifier.fillMaxWidth().weight(1f)) {
            if (gauges.columns.isEmpty()) {
                Label("켜 둔 항목은 모두 국내 종목에만 있습니다.")
                return@Row
            }
            GaugeColumn("", "", view, Modifier.width(PERIOD_WIDTH), fresh = true) { period ->
                Label("${period}일", Modifier.align(Alignment.Start).padding(bottom = 18.dp))
            }
            for ((measure, gauge) in gauges.columns) {
                // 가격과 등락률은 시세를 따라 움직인다.
                val current = priceFresh || measure != Measure.PRICE && measure != Measure.CHANGE
                MeasureColumn(measure, gauge, current && isFresh(measure), hasFailed(measure), view)
            }
        }
    }
}

@Composable
private fun Profit(item: Holdings.Item, country: Country, modifier: Modifier) {
    val profit = item.profitLoss
    val amount = signed(profit.amountAfterCost, if (country == Country.KR) ::formatKrw else ::formatUsd)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Label("손익")
        SmallText("$amount  ${formatRate(profit.rateAfterCost)}", signColor(profit.amountAfterCost))
    }
}

@Composable
private fun RowScope.MeasureColumn(measure: Measure, gauge: Gauge, fresh: Boolean, failed: Boolean, view: CardView) {
    val note = gauge.partial?.title ?: gauge.asOf?.let { "${it.monthValue}/${it.dayOfMonth}" }
    val value = if (measure.hasValue) gauge.value?.let { formatValue(measure, it) } ?: "–" else ""
    val weight = COLUMN_WEIGHT + LETTER_WEIGHT * (measure.title.length - 3).coerceAtLeast(0)
    GaugeColumn(listOfNotNull(measure.title, note).joinToString(" "), value, view, Modifier.weight(weight), fresh, failed) { period ->
        val score = gauge.scores[PERIODS.indexOf(period)]
        Dial(score?.position, score?.let { gaugeZone(it.level) }, Modifier.fillMaxWidth().weight(1f).padding(horizontal = 2.dp))
        Text("${score?.level ?: "–"}", style = GAUGE_LEVEL)
        Label(score?.z?.let(::formatZ) ?: "–")
    }
}

/** 머리글 아래에 기간마다 한 칸씩 둔다. 제목 아래에 값이 있는 열이 하나라도 있으면 다른 열도 자리를 비워 줄을 맞춘다. */
@Composable
private fun GaugeColumn(
    title: String,
    value: String,
    view: CardView,
    modifier: Modifier,
    fresh: Boolean,
    failed: Boolean = false,
    cell: @Composable ColumnScope.(Int) -> Unit,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        val colors = MaterialTheme.colorScheme
        val dimmed = Modifier.dimmedUnless(fresh)
        // 받지 못했다는 알림은 멈춘 값과 달리 흐리게 하지 않는다.
        SmallText(
            title,
            if (failed) colors.error else colors.onSurfaceVariant,
            Modifier.height(TITLE_HEIGHT).then(if (failed) Modifier else dimmed),
        )
        if (view.showsValues) Label(value, dimmed.height(VALUE_HEIGHT))
        for (period in view.periods) {
            Column(
                dimmed.fillMaxWidth().weight(1f).padding(top = 1.dp),
                verticalArrangement = Arrangement.Bottom,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { cell(period) }
        }
    }
}

/** 반원 계기판. [current] 구간만 밝게 하고, [position]이 null이면 바늘을 그리지 않는다. */
@Composable
fun Dial(position: Double?, current: GaugeZone?, modifier: Modifier) {
    val needle = MaterialTheme.colorScheme.onSurface
    Canvas(modifier) {
        val stroke = ARC_WIDTH.toPx()
        val hub = NEEDLE_WIDTH.toPx() * 1.5f
        val outer = min(size.width / 2, size.height - hub)
        val radius = outer - stroke / 2
        val center = Offset(size.width / 2, size.height - hub)
        for (zone in GAUGE_ZONES) {
            drawArc(
                color = if (zone == current) zone.color else zone.color.copy(alpha = UNLIT_ZONE_ALPHA),
                startAngle = angle(zone.from / 100.0) + ZONE_GAP_DEGREES / 2,
                sweepAngle = angle(zone.to / 100.0) - angle(zone.from / 100.0) - ZONE_GAP_DEGREES,
                useCenter = false,
                topLeft = center - Offset(radius, radius),
                size = Size(radius * 2, radius * 2),
                style = Stroke(stroke),
            )
        }
        if (position != null) {
            val radians = angle(position) * PI / 180
            // 바깥 구간은 좁아서 바늘이 호에 닿으면 색이 가려진다.
            val length = outer - stroke - NEEDLE_WIDTH.toPx()
            val tip = center + Offset((cos(radians) * length).toFloat(), (sin(radians) * length).toFloat())
            drawLine(needle, center, tip, NEEDLE_WIDTH.toPx(), StrokeCap.Round)
            drawCircle(needle, hub, center)
        }
    }
}

/** 왼쪽 끝이 0, 위가 0.5, 오른쪽 끝이 1인 그리기 각도. */
private fun angle(position: Double): Float = 180f + position.toFloat() * 180f
