package io.github.yong203.quant.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.time.Duration.Companion.milliseconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenLockTest {
    private val button = Offset(110f, 10f)
    private val elsewhere = Offset(50f, 300f)
    private val lock = ScreenLock().apply { this.button = Rect(100f, 0f, 160f, 48f) }

    @Test
    fun `새로 켜면 풀려 있고, 잠근 뒤 단추를 1초 누르고 있어야 풀린다`() {
        assertFalse(lock.locked)
        lock.lock()
        lock.press(button, 0.milliseconds)
        lock.hold(500.milliseconds)
        assertEquals(0.5f, lock.progress, 0.001f)
        lock.hold(999.milliseconds)
        assertTrue(lock.locked)
        lock.hold(1000.milliseconds)
        assertFalse(lock.locked)
        assertEquals(0f, lock.progress, 0f)
        lock.release()
        assertEquals(0, lock.hints)
    }

    @Test
    fun `일찍 떼면 처음부터 다시 눌러야 하고 푸는 방법을 알린다`() {
        lock.lock()
        lock.press(button, 0.milliseconds)
        lock.hold(900.milliseconds)
        lock.release()
        assertEquals(0f, lock.progress, 0f)
        assertEquals(1, lock.hints)
        lock.hold(5000.milliseconds)
        lock.press(button, 5000.milliseconds)
        lock.hold(5200.milliseconds)
        assertTrue(lock.locked)
    }

    @Test
    fun `단추가 아닌 곳은 오래 눌러도 풀리지 않고 방법만 알린다`() {
        lock.lock()
        lock.press(elsewhere, 0.milliseconds)
        lock.hold(3000.milliseconds)
        lock.release()
        assertTrue(lock.locked)
        assertEquals(1, lock.hints)
    }

    @Test
    fun `누르는 도중에 오류로 풀렸다가 다시 잠그면 처음 상태다`() {
        lock.lock()
        lock.press(button, 0.milliseconds)
        lock.hold(900.milliseconds)
        lock.unlock()
        lock.lock()
        lock.hold(2000.milliseconds)
        assertTrue(lock.locked)
        assertFalse(lock.held)
    }
}
