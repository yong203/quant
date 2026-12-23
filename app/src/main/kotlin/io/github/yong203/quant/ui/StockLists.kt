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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
    Column(modifier.padding(16.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SummaryRow("총 평가금액", holdings.marketValue.amount, rate = null)
        SummaryRow("총손익", total.amountAfterCost, total.rateAfterCost)
        SummaryRow("오늘 손익 (공제 전)", daily.amount, daily.rate)
    }
}

/** 손익이면 [rate]를 함께 보이고 부호로 색을 정한다. */
@Composable
private fun SummaryRow(title: String, amounts: Amounts, rate: BigDecimal?) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        val profit = rate != null
        Column(horizontalAlignment = Alignment.End) {
            Amount(amounts.krw, profit, ::formatKrw)
            amounts.usd?.let { Amount(it, profit, ::formatUsd) }
        }
        rate?.let { Text(formatRate(it), color = signColor(it)) }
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
    StockRow(item.name, selected, onClick) {
        Row {
            Text(
                "${formatQuantity(item.quantity)} · 평균 ${formatPrice(item.averagePurchasePrice, country)}",
                Modifier.weight(1f).dimmedUnless(fresh),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // 실시간 시세가 아직 없으면 보유 조회에 담긴 현재가를 쓴다.
            if (quote != null) {
                PriceText(quote, country, live)
            } else {
                Text(formatPrice(item.lastPrice, country), Modifier.dimmedUnless(fresh))
            }
        }
        val profit = item.profitLoss
        Text(
            "손익 ${signed(profit.amountAfterCost, format)} (${formatRate(profit.rateAfterCost)})",
            Modifier.align(Alignment.End).dimmedUnless(fresh),
            style = MaterialTheme.typography.bodyMedium,
            color = signColor(profit.amountAfterCost),
        )
    }
}

@Composable
fun WatchPanel(
    watchlist: Watchlist,
    watched: List<Stock>,
    catalog: StockCatalog,
    quotes: Map<String, Quote>,
    live: Boolean,
    selected: String?,
    onSelect: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf(false) }

    Row(Modifier.padding(12.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("종목 이름이나 코드로 검색해 추가") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        if (query.isNotEmpty()) {
            TextButton(onClick = { query = "" }) { Text("닫기") }
        } else if (watched.isNotEmpty()) {
            TextButton(onClick = { editing = !editing }) { Text(if (editing) "완료" else "편집") }
        }
    }
    when {
        query.isNotBlank() -> SearchResults(query, watchlist, watched, catalog)
        watched.isEmpty() -> Message("위에서 종목을 검색해 관심 종목에 추가하세요.")
        else -> LazyColumn {
            itemsIndexed(watched, key = { _, stock -> stock.symbol }) { index, stock ->
                StockRow(stock.name, stock.symbol == selected, onClick = { onSelect(stock.symbol) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SymbolText(stock, Modifier.weight(1f))
                        if (editing) {
                            TextButton({ watchlist.move(stock.symbol, -1) }, enabled = index > 0) { Text("위로") }
                            TextButton({ watchlist.move(stock.symbol, 1) }, enabled = index < watched.lastIndex) {
                                Text("아래로")
                            }
                            TextButton({ watchlist.remove(stock.symbol) }) { Text("삭제") }
                        } else {
                            quotes[stock.symbol]?.let { PriceText(it, stock.country, live) } ?: Text("–")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResults(query: String, watchlist: Watchlist, watched: List<Stock>, catalog: StockCatalog) {
    val stocks by catalog.stocks.collectAsState()
    val results by produceState(emptyList<Stock>(), stocks, query) {
        value = withContext(Dispatchers.Default) { searchStocks(stocks, query) }
    }
    if (results.isEmpty()) {
        Message(if (stocks.isEmpty()) "종목 목록을 받는 중입니다…" else "찾는 종목이 없습니다.")
        return
    }
    LazyColumn {
        items(results, key = { it.symbol }) { stock ->
            val added = watched.any { it.symbol == stock.symbol }
            val toggle = { if (added) watchlist.remove(stock.symbol) else watchlist.add(stock) }
            StockRow(stock.name, selected = false, onClick = toggle) {
                Row {
                    SymbolText(stock, Modifier.weight(1f))
                    Text(if (added) "추가됨" else "추가", color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun StockRow(name: String, selected: Boolean, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val background = if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent
    Column(Modifier.fillMaxWidth().background(background).clickable(onClick = onClick).padding(16.dp, 10.dp)) {
        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
private fun SymbolText(stock: Stock, modifier: Modifier) = Text(
    "${stock.symbol} · ${if (stock.country == Country.KR) "국내" else "미국"}",
    modifier,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun PriceText(quote: Quote, country: Country, live: Boolean) {
    val color = signColor(quote.changeRate)
    Row(
        modifier = Modifier.dimmedUnless(live && quote.realtime),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!quote.realtime) Text("실시간 아님", color = MaterialTheme.colorScheme.error)
        Text(formatPrice(quote.price, country), color = color)
        quote.changeRate?.let { Text(formatRate(it), color = color) }
    }
}

@Composable
private fun Message(text: String) = Text(text, Modifier.padding(16.dp))
