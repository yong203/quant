package io.github.yong203.quant.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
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
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val WIDTH = 360.dp

/** 끌 때 자리가 정확히 바뀌도록 모든 줄의 높이가 같다. */
private val ROW_HEIGHT = 56.dp

/** 답하지 않으면 그만 묻는 시간. */
private val ASK_SHOWN = 4.seconds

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
    val removal = remember { Removal() }
    LaunchedEffect(removal.asked) {
        delay(ASK_SHOWN)
        removal.cancel()
    }
    TopPanel(onClose, Modifier.width(WIDTH).onPress(removal::touch)) {
        Column {
            Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                SearchField(query, Modifier.weight(1f).focusRequester(focus))
                TextAction("닫기", onClose)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            if (query.text.isBlank()) {
                val symbols = watched.map { it.symbol }.toSet()
                EditList(
                    // 뒤의 화면에 보이는 순서 그대로 보인다.
                    watched = order.arrange(shownStocks(holdings, watched)).filter { it.symbol in symbols },
                    held = held,
                    order = order,
                    onOrderChange = onOrderChange,
                    removal = removal,
                    onRemove = watchlist::remove,
                )
            } else {
                SearchResults(query.text.toString(), watchlist::add, watched, held, catalog)
            }
        }
    }
}

/** 삭제를 한 번 더 묻는 상태. 한 번에 한 종목만 묻는다. */
class Removal {
    /** 삭제할지 묻고 있는 종목의 코드. */
    var asked by mutableStateOf<String?>(null)
        private set

    /** 묻고 있는 줄이 화면에 있는 곳. */
    var bounds = Rect.Zero

    fun ask(symbol: String) {
        bounds = Rect.Zero
        asked = symbol
    }

    fun cancel() {
        asked = null
    }

    /** 묻고 있는 줄이 아닌 곳을 누르면 그만 묻는다. */
    fun touch(at: Offset) {
        if (!bounds.contains(at)) cancel()
    }
}

/** 손가락이 닿은 곳을 화면 좌표로 알린다. 안의 단추와 스크롤에는 영향이 없다. */
@Composable
private fun Modifier.onPress(press: (Offset) -> Unit): Modifier {
    var origin by remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { origin = it.positionInRoot() }.pointerInput(Unit) {
        awaitEachGesture { press(awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position + origin) }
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
    removal: Removal,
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
            val asked = removal.asked == stock.symbol
            val asking = if (asked) Modifier.onGloballyPositioned { removal.bounds = it.boundsInRoot() } else Modifier
            Row(moved.height(ROW_HEIGHT).then(asking), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(TOUCH), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_drag_handle), "끌어서 옮기기", tint = colors.onSurfaceVariant)
                }
                Column(Modifier.weight(1f)) {
                    StockName(stock.name)
                    if (asked) Text("삭제할까요?") else Label(if (stock.symbol in held) "${stock.symbol} 보유 중" else stock.symbol)
                }
                // 처음 누른 자리에는 취소가 오게 해 두 번 연달아 눌러도 지워지지 않는다.
                if (asked) {
                    RowButton("삭제") {
                        removal.cancel()
                        onRemove(stock.symbol)
                    }
                    TextAction("취소", removal::cancel, Modifier.padding(start = 8.dp))
                } else {
                    TextAction("삭제", { removal.ask(stock.symbol) })
                }
            }
        }
    }
}

@Composable
private fun SearchResults(query: String, onAdd: (Stock) -> Unit, watched: List<Stock>, held: Set<String>, catalog: StockCatalog) {
    val stocks by catalog.stocks.collectAsState()
    val results by produceState<List<Stock>?>(null, stocks, query) {
        value = withContext(Dispatchers.Default) { searchStocks(stocks, query) }
    }
    val found = results ?: return
    if (found.isEmpty()) {
        Message(if (stocks.isEmpty()) "종목 목록을 받는 중입니다…" else "찾는 종목이 없습니다.")
        return
    }
    val colors = MaterialTheme.colorScheme
    LazyColumn {
        items(found, key = { it.symbol }) { stock ->
            val added = watched.any { it.symbol == stock.symbol }
            Row(
                Modifier.fillMaxWidth().height(ROW_HEIGHT).background(if (added) colors.surface else Color.Transparent).padding(start = 16.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    StockName(stock.name)
                    val country = if (stock.country == Country.KR) "국내" else "미국"
                    Label("${stock.symbol} $country" + if (stock.symbol in held) " 보유 중" else "")
                }
                if (added) Added() else RowButton("추가") { onAdd(stock) }
            }
        }
    }
}

/** 창의 바탕에서도 누를 수 있는 것이 드러나게 테두리를 밝게 한 단추. */
@Composable
private fun RowButton(text: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    OutlinedButton(
        onClick,
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.onSurface),
        border = BorderStroke(1.dp, colors.onSurfaceVariant),
    ) { Text(text) }
}

/** 누를 수 있는 "추가"와 헷갈리지 않게 단추 모양을 하지 않는다. */
@Composable
private fun Added() = Row(
    Modifier.padding(end = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp))
    Text("추가됨")
}
