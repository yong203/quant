package io.github.yong203.quant.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.yong203.quant.R
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** 잠금을 풀 때 누르고 있어야 하는 시간. */
val UNLOCK_HOLD = 1.seconds
private val HINT_SHOWN = 2.seconds

/** 화면 터치 잠금. 단추를 [UNLOCK_HOLD] 동안 누르고 있어야만 풀린다. 시각은 부르는 쪽의 단조 시계다. */
class ScreenLock(locked: Boolean = false) {
    var locked by mutableStateOf(locked)
        private set

    /** 푸는 동안의 진행. 0이면 누르고 있지 않다. */
    var progress by mutableFloatStateOf(0f)
        private set

    /** 푸는 방법을 알릴 때마다 하나씩 는다. */
    var hints by mutableIntStateOf(0)
        private set

    private var heldSince by mutableStateOf<Duration?>(null)
    val held get() = heldSince != null

    /** 화면에서 단추가 있는 곳. */
    var button = Rect.Zero

    fun lock() {
        locked = true
        hints = 0
        letGo()
    }

    fun unlock() {
        locked = false
        letGo()
    }

    /** 잠긴 화면에 손가락이 닿았다. 단추가 아니면 푸는 방법만 알린다. */
    fun press(at: Offset, now: Duration) {
        if (button.contains(at)) heldSince = now else hint()
    }

    /** 단추를 계속 누르고 있다. */
    fun hold(now: Duration) {
        val since = heldSince ?: return
        progress = ((now - since) / UNLOCK_HOLD).toFloat().coerceIn(0f, 1f)
        if (progress >= 1f) unlock()
    }

    /** 손가락을 떼거나 단추에서 벗어났다. */
    fun release() {
        if (held) hint()
        letGo()
    }

    fun hint() {
        hints++
    }

    private fun letGo() {
        heldSince = null
        progress = 0f
    }

    companion object {
        val Saver = Saver<ScreenLock, Boolean>({ it.locked }, { ScreenLock(it) })
    }
}

/** 상단의 잠금 단추. 잠긴 동안의 손가락은 [LockedScreen]이 받는다. */
@Composable
fun LockButton(lock: ScreenLock, onLock: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val content = if (lock.locked) colors.surface else colors.onSurface
    Box(
        Modifier
            .onGloballyPositioned { lock.button = it.boundsInRoot() }
            .height(TOUCH)
            .clickable(enabled = !lock.locked, role = Role.Button, onClick = onLock)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        val background = if (!lock.locked) {
            Modifier
        } else {
            // 누르는 동안 왼쪽부터 다시 차오른다.
            Modifier.clip(MaterialTheme.shapes.small).drawBehind {
                val held = lock.progress
                drawRect(if (held > 0) colors.outline else colors.onSurface)
                drawRect(colors.onSurface, size = size.copy(width = size.width * held))
            }
        }
        Row(
            background.height(32.dp).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(if (lock.locked) R.drawable.ic_lock else R.drawable.ic_lock_open), null, Modifier.size(18.dp), content)
            Text(if (lock.locked) "잠김" else "잠금", color = content)
        }
    }
}

/** 잠긴 동안 화면 전체를 덮어 터치와 뒤로 가기를 막고 시스템 막대를 숨긴다. */
@Composable
fun LockedScreen(lock: ScreenLock) {
    HiddenSystemBars()
    BackHandler { lock.hint() }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(lock.held) {
        while (lock.held) lock.hold(withFrameNanos { it.nanoseconds })
        if (!lock.locked) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    val hinting by produceState(false, lock.hints) {
        value = lock.hints > 0
        delay(HINT_SHOWN)
        value = false
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.positionInRoot() }
            .pointerInput(lock) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    lock.press(down.position + origin, System.nanoTime().nanoseconds)
                    try {
                        do {
                            val event = awaitPointerEvent()
                            val finger = event.changes.find { it.id == down.id }
                            event.changes.forEach { it.consume() }
                        } while (finger != null && finger.pressed && lock.button.contains(finger.position + origin))
                    } finally {
                        lock.release()
                    }
                }
            },
    ) {
        if (hinting) {
            Surface(
                Modifier.align(Alignment.TopEnd).padding(top = TOUCH + 8.dp, end = 8.dp),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Text("잠금을 길게 누르면 풀립니다", Modifier.padding(16.dp, 12.dp), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** 홈, 뒤로, 작업 줄을 숨긴다. 가장자리를 쓸면 잠깐 나왔다가 다시 숨는다. */
@Composable
private fun HiddenSystemBars() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
}
