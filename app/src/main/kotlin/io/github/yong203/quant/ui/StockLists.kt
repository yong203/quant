package io.github.yong203.quant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.yong203.quant.monitor.Feed
import io.github.yong203.quant.monitor.Quote
import io.github.yong203.quant.monitor.Stock
import io.github.yong203.quant.monitor.StockCatalog
import io.github.yong203.quant.monitor.Watchlist
import io.github.yong203.quant.monitor.searchStocks
import io.github.yong203.quant.toss.Amounts
import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.Holdings
import java.math.BigDecimal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun HoldingsPanel(
    feed: Feed<Holdings>,
    quotes: Map<String, Quote>,
    live: Boolean,
    selected: String?,
    onSelect: (String) -> Unit,
) {
    feed.error?.let {
        Text(errorMessage(it), Modifier.padding(16.dp, 8.dp), color = MaterialTheme.colorScheme.error)
    }
    val holdings = feed.value
    if (holdings == null) {
        if (feed.error == null) Message(if (feed.fresh) "조회할 수 있는 계좌가 없습니다." else "보유 주식을 불러오는 중…")
        return
    }
    Summary(holdings, Modifier.dimmedUnless(feed.fresh))
    HorizontalDivider()
    if (holdings.items.isEmpty()) Message("보유 주식이 없습니다.")
    LazyColumn {
        items(holdings.items, key = { it.symbol }) { item ->
            HoldingRow(item, quotes[item.symbol], live, feed.fresh, item.symbol == selected) { onSelect(item.symbol) }
        }
    }
}

@Composable
private fun Summary(holdings: Holdings, modifier: Modifier) {
    val total = holdings.profitLoss
    val daily = holdings.dailyProfitLoss
    Column(modifier.padding(16.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SummaryRow("총 평가금액", holdings.marketValue.amount, rate = null)
        SummaryRow("총손익", total.amountAfterCost, total.rateAfterCost)
        SummaryRow("오늘 손익 (공제 전)", daily.amount, daily.rate)
    }
}

/** 손익이면 [rate]를 함께 보이고 부호로 색을 정한다. */
@Composable
private fun SummaryRow(title: String, amounts: Amounts, rate: BigDecimal?) {
    val profit = rate != null
    Row {
        Label(title, Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Amount(amounts.krw, profit, ::formatKrw)
            amounts.usd?.let { Amount(it, profit, ::formatUsd) }
            rate?.let { RateText(it) }
        }
    }
}

@Composable
private fun Amount(value: BigDecimal, profit: Boolean, format: (BigDecimal) -> String) = Text(
    text = if (profit) signed(value, format) else format(value),
    color = if (profit) signColor(value) else Color.Unspecified,
)

@Composable
private fun HoldingRow(
    item: Holdings.Item,
    quote: Quote?,
    live: Boolean,
    fresh: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val country = item.country ?: if (item.currency == "KRW") Country.KR else Country.US
    val format = { value: BigDecimal -> if (country == Country.KR) formatKrw(value) else formatUsd(value) }
    val profit = item.profitLoss
    val profitColor = signColor(profit.amountAfterCost)
    StockRow(selected, onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StockName(item.name, Modifier.weight(1f))
            // 실시간 시세가 아직 없으면 보유 조회에 담긴 현재가를 쓴다.
            if (quote != null) PriceText(quote, country, live) else PriceText(item.lastPrice, country, fresh)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 좁으면 수량과 평균 매수가 사이에서만 줄을 바꾼다.
            Label(
                "${formatQuantity(item.quantity)}  평균\u00A0${formatPrice(item.averagePurchasePrice, country)}",
                Modifier.weight(1f).dimmedUnless(fresh),
            )
            if (quote != null) RateText(quote.changeRate, Modifier.dimmedUnless(live && quote.realtime))
        }
        if (quote?.realtime == false) NotRealtime()
        Row(Modifier.dimmedUnless(fresh), verticalAlignment = Alignment.CenterVertically) {
            Label("손익", Modifier.weight(1f))
            Text(signed(profit.amountAfterCost, format), color = profitColor)
            Text(formatRate(profit.rateAfterCost), Modifier.padding(start = 8.dp), color = profitColor)
        }
    }
}

@Composable
fun WatchPanel(
    watchlist: Watchlist,
    watched: List<Stock>,
    editing: Boolean,
    quotes: Map<String, Quote>,
    live: Boolean,
    selected: String?,
    onSelect: (String) -> Unit,
) {
    if (watched.isEmpty()) {
        Message("위의 검색 버튼으로 종목을 찾아 관심 종목에 추가하세요.")
        return
    }
    LazyColumn {
        itemsIndexed(watched, key = { _, stock -> stock.symbol }) { index, stock ->
            val quote = quotes[stock.symbol]
            StockRow(stock.symbol == selected, onClick = { onSelect(stock.symbol) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        StockName(stock.name)
                        Label(stock.symbol)
                        if (quote?.realtime == false && !editing) NotRealtime()
                    }
                    if (editing) {
                        TextAction("위로", { watchlist.move(stock.symbol, -1) }, enabled = index > 0)
                        TextAction("아래로", { watchlist.move(stock.symbol, 1) }, enabled = index < watched.lastIndex)
                        TextAction("삭제", { watchlist.remove(stock.symbol) })
                    } else if (quote != null) {
                        Column(Modifier.padding(start = 8.dp), horizontalAlignment = Alignment.End) {
                            PriceText(quote, stock.country, live)
                            RateText(quote.changeRate, Modifier.dimmedUnless(live && quote.realtime))
                        }
                    } else {
                        Text("–")
                    }
                }
            }
        }
    }
}

@Composable
fun SearchPanel(query: String, watchlist: Watchlist, watched: List<Stock>, catalog: StockCatalog) {
    val stocks by catalog.stocks.collectAsState()
    val results by produceState(emptyList<Stock>(), stocks, query) {
        value = withContext(Dispatchers.Default) { searchStocks(stocks, query) }
    }
    if (results.isEmpty()) {
        if (query.isNotBlank()) Message(if (stocks.isEmpty()) "종목 목록을 받는 중입니다…" else "찾는 종목이 없습니다.")
        return
    }
    LazyColumn {
        items(results, key = { it.symbol }) { stock ->
            val added = watched.any { it.symbol == stock.symbol }
            val toggle = { if (added) watchlist.remove(stock.symbol) else watchlist.add(stock) }
            StockRow(selected = false, onClick = toggle) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        StockName(stock.name)
                        Label("${stock.symbol} ${if (stock.country == Country.KR) "국내" else "미국"}")
                    }
                    val colors = MaterialTheme.colorScheme
                    Text(if (added) "추가됨" else "추가", color = if (added) colors.onSurfaceVariant else colors.onSurface)
                }
            }
        }
    }
}

@Composable
private fun StockRow(selected: Boolean, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val background = if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent
    Column(
        Modifier.fillMaxWidth().background(background).clickable(onClick = onClick).padding(16.dp, 8.dp),
        content = content,
    )
}

@Composable
fun StockName(name: String, modifier: Modifier = Modifier) =
    Text(name, modifier, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)

@Composable
fun Label(text: String, modifier: Modifier = Modifier) =
    SmallText(text, MaterialTheme.colorScheme.onSurfaceVariant, modifier)

@Composable
fun SmallText(text: String, color: Color, modifier: Modifier = Modifier) =
    Text(text, modifier, color = color, maxLines = 1, style = MaterialTheme.typography.labelMedium)

@Composable
fun NotRealtime() = SmallText("실시간 아님", MaterialTheme.colorScheme.error)

@Composable
fun PriceText(quote: Quote, country: Country, live: Boolean) =
    PriceText(quote.price, country, fresh = live && quote.realtime)

@Composable
fun PriceText(price: BigDecimal, country: Country, fresh: Boolean) =
    Text(formatPrice(price, country), Modifier.dimmedUnless(fresh), style = MaterialTheme.typography.titleMedium)

@Composable
fun RateText(rate: BigDecimal?, modifier: Modifier = Modifier, align: TextAlign? = null) =
    Text(rate?.let(::formatRate) ?: "–", modifier, color = signColor(rate), textAlign = align)

@Composable
fun Message(text: String) = Text(text, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
