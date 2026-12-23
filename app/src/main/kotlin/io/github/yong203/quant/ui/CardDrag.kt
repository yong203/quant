package io.github.yong203.quant.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.toSize
import io.github.yong203.quant.monitor.CardOrder
import io.github.yong203.quant.monitor.Stock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 손가락이 위아래 끝에서 이만큼 안에 들어오면 스크롤한다. */
private val SCROLL_EDGE = 72.dp

/** 끝에 닿았을 때의 초당 스크롤 거리. */
private val SCROLL_SPEED = 900.dp

/**
 * 길게 눌러 카드를 옮기는 동작. 카드가 아니라 격자가 손가락을 따라가므로 카드가 새로 그려져도 끊기지 않는다.
 * 옮기는 동안에는 [CardDrag] 안의 순서만 바꾸고, 놓을 때 한 번 저장한다.
 *
 * @param padding 격자의 안쪽 여백(px). 격자가 알려 주는 카드 위치에는 들어 있지 않다.
 */
class CardDrag(
    private val grid: LazyGridState,
    private val scope: CoroutineScope,
    private val padding: Float,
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

    /** 카드 위치와 같은 좌표의 손가락 위치. */
    private var pointer by mutableStateOf(Offset.Zero)
    private var start = Offset.Zero
    private var grab = Offset.Zero
    private var size = Size.Zero

    /** 지금 보일 순서의 종목. */
    fun arrange(stocks: List<Stock>, saved: CardOrder, save: (CardOrder) -> Unit): List<Stock> {
        this.stocks = stocks
        this.saved = saved
        this.save = save
        return (moving ?: saved).arrange(stocks)
    }

    /** 놓은 순서가 저장돼 돌아오면 저장된 것을 따른다. */
    fun onSaved() {
        if (held == null) moving = null
    }

    /** 들려 있거나 제자리로 돌아가는 중인지. */
    fun isLifted(symbol: String) = symbol == held || symbol == settling

    /** 원래 자리에서 옮겨 그릴 거리. */
    fun offset(symbol: String): Offset = when (symbol) {
        held -> item(symbol)?.let { pointer - grab - it.offset.toOffset() } ?: Offset.Zero
        settling -> settle.value
        else -> Offset.Zero
    }

    suspend fun detect(input: PointerInputScope) = input.awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val press = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
        if (!lift(press.position)) return@awaitEachGesture
        try {
            while (true) {
                // 카드와 스크롤보다 먼저 받아 소비하므로 놓을 때 상세 화면이 열리지 않는다.
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.find { it.id == press.id }
                event.changes.forEach { it.consume() }
                if (change == null || !change.pressed) break
                pointer = change.position.inGrid()
                hover()
            }
        } finally {
            drop()
        }
    }

    private fun lift(position: Offset): Boolean {
        val at = position.inGrid()
        val card = grid.layoutInfo.visibleItemsInfo.find { Rect(it.offset.toOffset(), it.size.toSize()).contains(at) }
            ?: return false
        pointer = at
        start = at
        grab = at - card.offset.toOffset()
        size = card.size.toSize()
        settling = null
        held = card.key as String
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

    /** 들린 카드의 가운데가 다른 카드 위에 오면 그 자리로 옮긴다. */
    private fun hover() {
        val symbol = held ?: return
        val shown = (moving ?: saved).arrange(stocks).map { it.symbol }
        // 방금 바꾼 순서로 아직 배치되지 않았으면 옛 위치와 비교하지 않는다.
        if (item(symbol)?.let { it.index != shown.indexOf(symbol) } == true) return
        val center = pointer - grab + Offset(size.width / 2, size.height / 2)
        val target = grid.layoutInfo.visibleItemsInfo.find {
            it.key != symbol && Rect(it.offset.toOffset(), it.size.toSize()).contains(center)
        } ?: return
        // 맨 위에 보이던 카드가 옮겨져도 격자가 그 카드를 따라 스크롤하지 않게 한다.
        grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
        moving = (moving ?: saved).move(shown, symbol, shown.indexOf(target.key))
    }

    private suspend fun scrollAtEdges() {
        var last = withFrameNanos { it }
        while (held != null) {
            val now = withFrameNanos { it }
            val seconds = (now - last) / 1e9f
            last = now
            val layout = grid.layoutInfo
            val above = layout.viewportStartOffset + edge - pointer.y
            val below = pointer.y - (layout.viewportEndOffset - edge)
            // 끝에 있는 카드를 들기만 했을 때는 스크롤하지 않는다.
            val pull = when {
                above > 0 && pointer.y < start.y -> -above
                below > 0 && pointer.y > start.y -> below
                else -> continue
            }
            grid.dispatchRawDelta((pull / edge).coerceIn(-1f, 1f) * speed * seconds)
            hover()
        }
    }

    private fun item(symbol: String) = grid.layoutInfo.visibleItemsInfo.find { it.key == symbol }

    private fun Offset.inGrid() = this - Offset(padding, padding)
}

@Composable
fun rememberCardDrag(grid: LazyGridState): CardDrag {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    return remember(grid, density) {
        with(density) {
            CardDrag(grid, scope, CARD_GAP.toPx(), SCROLL_EDGE.toPx(), SCROLL_SPEED.toPx()) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
    }
}

fun Modifier.cardDrag(drag: CardDrag) = pointerInput(drag) { drag.detect(this) }
