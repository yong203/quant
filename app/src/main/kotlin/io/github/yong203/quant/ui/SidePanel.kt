package io.github.yong203.quant.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.yong203.quant.R
import io.github.yong203.quant.monitor.Feed
import io.github.yong203.quant.monitor.Quote
import io.github.yong203.quant.monitor.Stock
import io.github.yong203.quant.monitor.StockCatalog
import io.github.yong203.quant.monitor.Watchlist
import io.github.yong203.quant.toss.Holdings

private val OPEN_WIDTH = 288.dp
private val STRIP_WIDTH = 96.dp

private const val HOLDINGS = 0
private const val WATCHED = 1

/** 왼쪽 종목 목록. 접으면 [stocks]의 이름과 등락률만 좁은 띠로 남는다. */
@Composable
fun SidePanel(
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    stocks: List<Stock>,
    holdings: Feed<Holdings>,
    watchlist: Watchlist,
    watched: List<Stock>,
    catalog: StockCatalog,
    quotes: Map<String, Quote>,
    live: Boolean,
    selected: String?,
    onSelect: (String) -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(HOLDINGS) }
    var searching by rememberSaveable { mutableStateOf(false) }
    val query = rememberTextFieldState()
    var editing by rememberSaveable { mutableStateOf(false) }
    val closeSearch = {
        searching = false
        query.clearText()
    }
    BackHandler(enabled = searching, onBack = closeSearch)

    Column(Modifier.width(if (open) OPEN_WIDTH else STRIP_WIDTH).fillMaxHeight()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconAction(R.drawable.ic_side_panel, if (open) "목록 접기" else "목록 펼치기") {
                closeSearch()
                editing = false
                onOpenChange(!open)
            }
            when {
                !open -> {}
                searching -> {
                    SearchField(query, Modifier.weight(1f))
                    TextAction("닫기", onClick = closeSearch)
                }
                else -> {
                    Choice("보유", tab == HOLDINGS) { tab = HOLDINGS }
                    Choice("관심", tab == WATCHED) { tab = WATCHED }
                    Spacer(Modifier.weight(1f))
                    if (tab == WATCHED) {
                        IconAction(R.drawable.ic_search, "종목 검색") {
                            editing = false
                            searching = true
                        }
                        if (watched.isNotEmpty()) TextAction(if (editing) "완료" else "편집", onClick = { editing = !editing })
                    }
                }
            }
        }
        HorizontalDivider()
        when {
            !open -> Strip(stocks, holdings, quotes, live, selected, onSelect)
            searching -> SearchPanel(query.text.toString(), watchlist, watched, catalog)
            tab == HOLDINGS -> HoldingsPanel(holdings, quotes, live, selected, onSelect)
            else -> WatchPanel(watchlist, watched, editing, quotes, live, selected, onSelect)
        }
    }
}

/** 나타나면 바로 입력할 수 있는 종목 검색 칸. */
@Composable
fun SearchField(query: TextFieldState, modifier: Modifier) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        state = query,
        modifier = modifier.focusRequester(focus),
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.onSurface),
        lineLimits = TextFieldLineLimits.SingleLine,
        decorator = { field ->
            Box(Modifier.padding(vertical = 14.dp)) {
                if (query.text.isEmpty()) {
                    Text("종목 이름이나 코드", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                field()
            }
        },
    )
}

@Composable
private fun Strip(
    stocks: List<Stock>,
    holdings: Feed<Holdings>,
    quotes: Map<String, Quote>,
    live: Boolean,
    selected: String?,
    onSelect: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val label = MaterialTheme.typography.labelMedium
    if (holdings.error != null) Text("보유 조회 실패", Modifier.padding(12.dp, 8.dp), style = label, color = colors.error)
    if (stocks.isEmpty()) Text("종목 없음", Modifier.padding(12.dp, 8.dp), style = label, color = colors.onSurfaceVariant)
    LazyColumn {
        items(stocks, key = { it.symbol }) { stock ->
            val quote = quotes[stock.symbol]
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(if (stock.symbol == selected) colors.surfaceVariant else Color.Transparent)
                    .clickable { onSelect(stock.symbol) }
                    .padding(12.dp, 8.dp),
            ) {
                Text(stock.name, style = label, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                RateText(quote?.changeRate, Modifier.align(Alignment.End).dimmedUnless(live && quote?.realtime == true))
            }
        }
    }
}
