package io.github.yong203.quant.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import io.github.yong203.quant.monitor.CardOrder
import io.github.yong203.quant.monitor.Stock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 손가락이 위아래 끝에서 이만큼 안에 들어오면 스크롤한다. */
private val SCROLL_EDGE = 72.dp

/** 끝에 닿았을 때의 초당 스크롤 거리. */
private val SCROLL_SPEED = 900.dp

/** 종목을 끌어 옮기는 격자나 목록. 종목 코드를 항목의 key로 쓴다. */
interface DragArea {
    class Place(val symbol: String, val index: Int, val bounds: Rect)

    /** 지금 보이는 종목의 자리. 안쪽 여백은 들어 있지 않다. */
    val places: List<Place>

    /** 안쪽 여백(px). */
    val padding: Float

    /** 옆으로도 옮길 수 있는지. */
    val sideways: Boolean
    val top: Int
    val bottom: Int

    fun scrollBy(delta: Float)

    /** 맨 위에 보이던 종목이 옮겨져도 그 종목을 따라 스크롤하지 않게, 배치하기 전에 지금 위치를 다시 요청한다. */
    fun keepScroll()
}

/** 순서가 바뀔 때 맨 위에 보이던 종목을 따라 스크롤하지 않고 지금 자리에 머문다. */
fun LazyGridState.keepScroll() = requestScrollToItem(firstVisibleItemIndex, firstVisibleItemScrollOffset)

private class GridArea(private val state: LazyGridState, override val padding: Float) : DragArea {
    override val places get() = state.layoutInfo.visibleItemsInfo.map {
        DragArea.Place(it.key as String, it.index, Rect(it.offset.toOffset(), it.size.toSize()))
    }
    override val sideways = true
    override val top get() = state.layoutInfo.viewportStartOffset
    override val bottom get() = state.layoutInfo.viewportEndOffset

    override fun scrollBy(delta: Float) {
        state.dispatchRawDelta(delta)
    }

    override fun keepScroll() = state.keepScroll()
}

private class ListArea(private val state: LazyListState) : DragArea {
    override val places get() = state.layoutInfo.visibleItemsInfo.map {
        val size = Size(state.layoutInfo.viewportSize.width.toFloat(), it.size.toFloat())
        DragArea.Place(it.key as String, it.index, Rect(Offset(0f, it.offset.toFloat()), size))
    }
    override val padding = 0f
    override val sideways = false
    override val top get() = state.layoutInfo.viewportStartOffset
    override val bottom get() = state.layoutInfo.viewportEndOffset

    override fun scrollBy(delta: Float) {
        state.dispatchRawDelta(delta)
    }

    override fun keepScroll() = state.requestScrollToItem(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
}

/**
 * 종목을 끌어 옮기는 동작. 종목이 아니라 [area]가 손가락을 따라가므로 종목이 새로 그려져도 끊기지 않는다.
 * 옮기는 동안에는 [StockDrag] 안의 순서만 바꾸고, 놓을 때 한 번 저장한다.
 *
 * @param handle 왼쪽 끝에서 이 너비(px) 안을 누르면 바로 들고, 나머지는 길게 눌러야 든다.
 */
class StockDrag(
    private val area: DragArea,
    private val scope: CoroutineScope,
    private val handle: Float,
    private val edge: Float,
    private val speed: Float,
    private val onLift: () -> Unit,
) {
    private var saved = CardOrder()
    private var stocks = emptyList<Stock>()
    private var save: (CardOrder) -> Unit = {}

    private var moving by mutableStateOf<CardOrder?>(null)
    private var held by mutableStateOf<String?>(null)
    private var settling by mutableStateOf<String?>(null)
    private val settle = Animatable(Offset.Zero, Offset.VectorConverter)

    /** [DragArea.places]와 같은 좌표의 손가락 위치. */
    private var pointer by mutableStateOf(Offset.Zero)
    private var start = Offset.Zero
    private var grab = Offset.Zero
    private var size = Size.Zero

    /** 지금 보일 순서의 종목. 순서가 바뀌면 [save]를 부른다. */
    @Composable
    fun arranged(stocks: List<Stock>, saved: CardOrder, save: (CardOrder) -> Unit): List<Stock> {
        val shown = arrange(stocks, saved, save)
        LaunchedEffect(saved) { onSaved() }
        DisposableEffect(shown.map { it.symbol }) {
            area.keepScroll()
            onDispose {}
        }
        return shown
    }

    private fun arrange(stocks: List<Stock>, saved: CardOrder, save: (CardOrder) -> Unit): List<Stock> {
        this.stocks = stocks
        this.saved = saved
        this.save = save
        return (moving ?: saved).arrange(stocks)
    }

    /** 놓은 순서가 저장돼 돌아오면 저장된 것을 따른다. */
    private fun onSaved() {
        if (held == null) moving = null
    }

    /** 들려 있거나 제자리로 돌아가는 중인지. */
    fun isLifted(symbol: String) = symbol == held || symbol == settling

    /** 원래 자리에서 옮겨 그릴 거리. */
    fun offset(symbol: String): Offset = when (symbol) {
        held -> place(symbol)?.let { pointer - grab - it.bounds.topLeft } ?: Offset.Zero
        settling -> settle.value
        else -> Offset.Zero
    }

    suspend fun detect(input: PointerInputScope) = input.awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val press = if (down.position.x < handle) down else awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
        if (!lift(press.position)) return@awaitEachGesture
        try {
            while (true) {
                // 안의 단추와 스크롤보다 먼저 받아 소비하므로 놓을 때 눌리거나 끄는 동안 스크롤되지 않는다.
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.find { it.id == press.id }
                event.changes.forEach { it.consume() }
                if (change == null || !change.pressed) break
                val at = change.position.inArea()
                pointer = if (area.sideways) at else at.copy(x = start.x)
                hover()
            }
        } finally {
            drop()
        }
    }

    private fun lift(position: Offset): Boolean {
        val at = position.inArea()
        val place = area.places.find { it.bounds.contains(at) } ?: return false
        pointer = at
        start = at
        grab = at - place.bounds.topLeft
        size = place.bounds.size
        settling = null
        held = place.symbol
        onLift()
        scope.launch { scrollAtEdges() }
        return true
    }

    private fun drop() {
        val symbol = held ?: return
        val from = offset(symbol)
        settling = symbol
        held = null
        moving?.let { if (it == saved) moving = null else save(it) }
        scope.launch {
            settle.snapTo(from)
            settle.animateTo(Offset.Zero)
            if (settling == symbol) settling = null
        }
    }

    /** 들린 종목의 가운데가 다른 종목 위에 오면 그 자리로 옮긴다. */
    private fun hover() {
        val symbol = held ?: return
        val shown = (moving ?: saved).arrange(stocks).map { it.symbol }
        // 방금 바꾼 순서로 아직 배치되지 않았으면 옛 위치와 비교하지 않는다.
        if (place(symbol)?.let { it.index != shown.indexOf(symbol) } == true) return
        val center = pointer - grab + Offset(size.width / 2, size.height / 2)
        val target = area.places.find { it.symbol != symbol && it.bounds.contains(center) } ?: return
        moving = (moving ?: saved).move(shown, symbol, shown.indexOf(target.symbol))
    }

    private suspend fun scrollAtEdges() {
        var last = withFrameNanos { it }
        while (held != null) {
            val now = withFrameNanos { it }
            val seconds = (now - last) / 1e9f
            last = now
            val above = area.top + edge - pointer.y
            val below = pointer.y - (area.bottom - edge)
            // 끝에 있는 종목을 들기만 했을 때는 스크롤하지 않는다.
            val pull = when {
                above > 0 && pointer.y < start.y -> -above
                below > 0 && pointer.y > start.y -> below
                else -> continue
            }
            area.scrollBy((pull / edge).coerceIn(-1f, 1f) * speed * seconds)
            hover()
        }
    }

    private fun place(symbol: String) = area.places.find { it.symbol == symbol }

    private fun Offset.inArea() = this - Offset(area.padding, area.padding)
}

/** 카드를 길게 눌러 옮긴다. */
@Composable
fun rememberStockDrag(grid: LazyGridState): StockDrag {
    val padding = with(LocalDensity.current) { CARD_GAP.toPx() }
    return rememberStockDrag(remember(grid, padding) { GridArea(grid, padding) }, handle = 0.dp)
}

/** 줄의 왼쪽 [handle]을 잡거나 줄을 길게 눌러 위아래로 옮긴다. */
@Composable
fun rememberStockDrag(list: LazyListState, handle: Dp): StockDrag =
    rememberStockDrag(remember(list) { ListArea(list) }, handle)

@Composable
private fun rememberStockDrag(area: DragArea, handle: Dp): StockDrag {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    return remember(area, handle, density) {
        with(density) {
            StockDrag(area, scope, handle.toPx(), SCROLL_EDGE.toPx(), SCROLL_SPEED.toPx()) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
    }
}

fun Modifier.stockDrag(drag: StockDrag) = pointerInput(drag) { drag.detect(this) }

/** 들린 종목의 모양. 다른 종목 위에 [background]로 떠서 손가락을 따라간다. */
fun Modifier.lifted(drag: StockDrag, symbol: String, background: Color, outline: Color) = zIndex(1f)
    .graphicsLayer {
        val offset = drag.offset(symbol)
        translationX = offset.x
        translationY = offset.y
    }
    .background(background, CORNER)
    .border(1.dp, outline, CORNER)
