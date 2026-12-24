package io.github.yong203.quant.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.yong203.quant.R
import io.github.yong203.quant.monitor.CardOrder
import io.github.yong203.quant.monitor.Stock
import io.github.yong203.quant.monitor.StockCatalog
import io.github.yong203.quant.monitor.Watchlist
import io.github.yong203.quant.monitor.searchStocks
import io.github.yong203.quant.monitor.shownStocks
import io.github.yong203.quant.toss.Country
import io.github.yong203.quant.toss.Holdings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val WIDTH = 360.dp

/** 끌 때 자리가 정확히 바뀌도록 모든 줄의 높이가 같다. */
private val ROW_HEIGHT = 56.dp

/**
 * 보던 화면 위에 겹쳐 여는 관심 종목 창. 검색어가 없으면 관심 종목을 편집하고, 있으면 찾아서 추가한다.
 * 여러 종목을 이어 고칠 수 있도록 바깥을 누르거나 닫을 때까지 열려 있다.
 */
@Composable
fun StocksWindow(
    watchlist: Watchlist,
    catalog: StockCatalog,
    holdings: Holdings?,
    order: CardOrder,
    onOrderChange: (CardOrder) -> Unit,
    onClose: () -> Unit,
) {
    val watched by watchlist.stocks.collectAsState()
    val held = holdings?.items.orEmpty().map { it.symbol }.toSet()
    val query = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    // 편집하려고 열었을 때 키보드가 가리지 않도록, 관심 종목이 없을 때만 바로 입력하게 한다.
    LaunchedEffect(Unit) { if (watched.isEmpty()) focus.requestFocus() }
    val colors = MaterialTheme.colorScheme
    BackHandler(onBack = onClose)
    val close by rememberUpdatedState(onClose)
    Box(Modifier.fillMaxSize()) {
        // 창 안의 빈 곳을 눌러도 닫히지 않도록 창을 감싸지 않고 뒤에 둔다. 상단 막대는 창을 연 채로도 쓸 수 있게 덮지 않는다.
        Box(Modifier.matchParentSize().padding(top = TOUCH).pointerInput(Unit) { detectTapGestures { close() } })
        // 상단 막대 아래에서 키보드 위까지만 쓴다.
        Surface(
            modifier = Modifier.align(Alignment.TopEnd).padding(top = TOUCH, end = 8.dp).imePadding().padding(bottom = 8.dp).width(WIDTH),
            shape = MaterialTheme.shapes.small,
            color = colors.surfaceVariant,
            contentColor = colors.onSurface,
            border = BorderStroke(1.dp, colors.outline),
        ) {
            Column {
                Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    SearchField(query, Modifier.weight(1f).focusRequester(focus))
                    TextAction("닫기", onClose)
                }
                HorizontalDivider(color = colors.outline)
                if (query.text.isBlank()) {
                    val symbols = watched.map { it.symbol }.toSet()
                    EditList(
                        // 뒤의 화면에 보이는 순서 그대로 보인다.
                        watched = order.arrange(shownStocks(holdings, watched)).filter { it.symbol in symbols },
                        held = held,
                        order = order,
                        onOrderChange = onOrderChange,
                        onRemove = watchlist::remove,
                    )
                } else {
                    SearchResults(query.text.toString(), watchlist, watched, held, catalog)
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: TextFieldState, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        state = query,
        modifier = modifier,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.onSurface),
        lineLimits = TextFieldLineLimits.SingleLine,
        decorator = { field ->
            Box(Modifier.padding(vertical = 14.dp)) {
                if (query.text.isEmpty()) {
                    Text("종목 이름이나 코드로 추가", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                field()
            }
        },
    )
}

@Composable
private fun EditList(
    watched: List<Stock>,
    held: Set<String>,
    order: CardOrder,
    onOrderChange: (CardOrder) -> Unit,
    onRemove: (String) -> Unit,
) {
    if (watched.isEmpty()) {
        Message("관심 종목이 없습니다. 위에서 찾아 추가하세요.")
        return
    }
    val list = rememberLazyListState()
    val drag = rememberStockDrag(list, handle = TOUCH)
    val colors = MaterialTheme.colorScheme
    val shown = drag.arranged(watched, order, onOrderChange)
    LazyColumn(Modifier.stockDrag(drag), list) {
        items(shown, key = { it.symbol }) { stock ->
            val moved = if (drag.isLifted(stock.symbol)) {
                Modifier.lifted(drag, stock.symbol, colors.surface, colors.outline)
            } else {
                Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
            }
            Row(moved.height(ROW_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(TOUCH), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_drag_handle), "끌어서 옮기기", tint = colors.onSurfaceVariant)
                }
                Column(Modifier.weight(1f)) {
                    StockName(stock.name)
                    Label(if (stock.symbol in held) "${stock.symbol} 보유 중" else stock.symbol)
                }
                TextAction("삭제", { onRemove(stock.symbol) })
            }
        }
    }
}

@Composable
private fun SearchResults(query: String, watchlist: Watchlist, watched: List<Stock>, held: Set<String>, catalog: StockCatalog) {
    val stocks by catalog.stocks.collectAsState()
    val results by produceState<List<Stock>?>(null, stocks, query) {
        value = withContext(Dispatchers.Default) { searchStocks(stocks, query) }
    }
    val found = results ?: return
    if (found.isEmpty()) {
        Message(if (stocks.isEmpty()) "종목 목록을 받는 중입니다…" else "찾는 종목이 없습니다.")
        return
    }
    LazyColumn {
        items(found, key = { it.symbol }) { stock ->
            val added = watched.any { it.symbol == stock.symbol }
            val toggle = { if (added) watchlist.remove(stock.symbol) else watchlist.add(stock) }
            StockRow(selected = false, onClick = toggle) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        StockName(stock.name)
                        val country = if (stock.country == Country.KR) "국내" else "미국"
                        Label("${stock.symbol} $country" + if (stock.symbol in held) " 보유 중" else "")
                    }
                    val colors = MaterialTheme.colorScheme
                    Text(if (added) "추가됨" else "추가", color = if (added) colors.onSurfaceVariant else colors.onSurface)
                }
            }
        }
    }
}
