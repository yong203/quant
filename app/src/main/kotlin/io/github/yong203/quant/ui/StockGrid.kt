package io.github.yong203.quant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.yong203.quant.monitor.CardOrder
import io.github.yong203.quant.monitor.Feed
import io.github.yong203.quant.monitor.Stock
import io.github.yong203.quant.toss.Holdings

val CARD_GAP = 4.dp

/**
 * 종목을 같은 크기의 칸에 놓는 격자. 순서가 바뀌면 칸을 천천히 옮긴다.
 *
 * @param lifted 들려 있는 종목의 모양. 들려 있지 않으면 null.
 */
@Composable
fun StockGrid(
    stocks: List<Stock>,
    grid: LazyGridState,
    columns: Int,
    height: Dp,
    modifier: Modifier = Modifier,
    lifted: (String) -> Modifier? = { null },
    cell: @Composable (Stock, Modifier) -> Unit,
) {
    // 칸의 크기는 바로 바뀌므로, 자리만 천천히 옮기면 칸이 겹친다. 크기가 바뀐 배치에서는 자리도 바로 바꾼다.
    val layout = columns to height
    var placed by remember { mutableStateOf(layout) }
    LaunchedEffect(layout) {
        withFrameNanos {}
        placed = layout
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = modifier.fillMaxSize(),
        state = grid,
        contentPadding = PaddingValues(CARD_GAP),
        horizontalArrangement = Arrangement.spacedBy(CARD_GAP),
        verticalArrangement = Arrangement.spacedBy(CARD_GAP),
    ) {
        items(stocks, key = { it.symbol }) { stock ->
            val place = lifted(stock.symbol)
                ?: if (placed == layout) Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null) else Modifier
            cell(stock, place.height(height))
        }
    }
}

/** 길게 눌러 끌면 순서를 바꾸는 격자. */
@Composable
fun DraggableStockGrid(
    stocks: List<Stock>,
    order: CardOrder,
    onOrderChange: (CardOrder) -> Unit,
    columns: Int,
    height: Dp,
    cell: @Composable (Stock, Modifier) -> Unit,
) {
    val grid = rememberLazyGridState()
    val drag = rememberStockDrag(grid)
    val colors = MaterialTheme.colorScheme
    StockGrid(
        stocks = drag.arranged(stocks, order, onOrderChange),
        grid = grid,
        columns = columns,
        height = height,
        modifier = Modifier.stockDrag(drag),
        lifted = { symbol ->
            if (drag.isLifted(symbol)) Modifier.lifted(drag, symbol, colors.surfaceVariant, colors.outline) else null
        },
        cell = cell,
    )
}

/** 종목이 하나도 없을 때 격자 대신 보이는 안내. */
@Composable
fun EmptyGrid(onOpenStocks: () -> Unit) {
    NoStocks()
    Box(Modifier.padding(horizontal = 16.dp)) { PrimaryButton("종목 추가", onOpenStocks) }
}

/** 종목은 있지만 카드에 볼 종목을 고르지 않았을 때 격자 대신 보이는 안내. */
@Composable
fun NoCards(onOpenStocks: () -> Unit) {
    Message("위의 “종목”에서 카드에 볼 종목을 켜세요.")
    Box(Modifier.padding(horizontal = 16.dp)) { PrimaryButton("종목 고르기", onOpenStocks) }
}

/** 보유 종목이 빠져 보일 수 있음을 격자 위에 알린다. */
@Composable
fun HoldingsError(holdings: Feed<Holdings>) {
    val error = holdings.error ?: return
    Text("보유 주식을 받지 못했습니다. " + errorMessage(error), Modifier.padding(16.dp, 8.dp), color = MaterialTheme.colorScheme.error)
}
