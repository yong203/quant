package io.github.yong203.quant.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemovalTest {
    private val removal = Removal()

    @Test
    fun `한 번에 한 종목만 묻는다`() {
        removal.ask("A")
        removal.ask("B")
        assertEquals("B", removal.asked)
        removal.cancel()
        assertNull(removal.asked)
    }

    @Test
    fun `묻고 있는 줄을 누르면 그대로 묻고, 다른 곳을 누르면 그만 묻는다`() {
        removal.ask("A")
        removal.bounds = Rect(0f, 100f, 300f, 156f)
        removal.touch(Offset(200f, 120f))
        assertEquals("A", removal.asked)
        removal.touch(Offset(200f, 160f))
        assertNull(removal.asked)
    }

    @Test
    fun `다른 종목을 물으면 앞 종목이 있던 자리는 다른 곳이다`() {
        removal.ask("A")
        removal.bounds = Rect(0f, 100f, 300f, 156f)
        removal.ask("B")
        removal.touch(Offset(200f, 120f))
        assertNull(removal.asked)
    }
}
