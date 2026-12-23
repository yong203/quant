package io.github.yong203.quant.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import io.github.yong203.quant.monitor.StockCatalog
import io.github.yong203.quant.monitor.Watchlist

private val WIDTH = 360.dp

/** 카드 화면 위에 겹쳐 여는 종목 검색. 여러 종목을 이어 추가하도록 바깥을 누르거나 닫을 때까지 열려 있다. */
@Composable
fun AddStock(watchlist: Watchlist, catalog: StockCatalog, onClose: () -> Unit) {
    val watched by watchlist.stocks.collectAsState()
    val query = rememberTextFieldState()
    val colors = MaterialTheme.colorScheme
    BackHandler(onBack = onClose)
    val close by rememberUpdatedState(onClose)
    Box(Modifier.fillMaxSize()) {
        // 창 안의 빈 곳을 눌러도 닫히지 않도록 창을 감싸지 않고 뒤에 둔다.
        Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { close() } })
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
                    SearchField(query, Modifier.weight(1f))
                    TextAction("닫기", onClose)
                }
                SearchPanel(query.text.toString(), watchlist, watched, catalog)
            }
        }
    }
}
