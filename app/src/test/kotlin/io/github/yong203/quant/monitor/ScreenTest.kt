package io.github.yong203.quant.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenTest {
    @Test
    fun `저장한 화면을 되살리고, 저장한 적이 없거나 모르는 값이면 상세 화면이다`() {
        for (screen in Screen.entries) assertEquals(screen, Screen.decode(screen.name))
        assertEquals(Screen.DETAIL, Screen.decode(null))
        assertEquals(Screen.DETAIL, Screen.decode("OTHER"))
    }

    @Test
    fun `종목을 눌러 들어간 상세에서는 들어온 화면으로 돌아간다`() {
        for (screen in listOf(Screen.QUOTES, Screen.CARDS)) {
            val detail = Route(screen).openStock()
            assertEquals(Screen.DETAIL, detail.screen)
            assertEquals(Route(screen), detail.back())
        }
    }

    @Test
    fun `상단에서 고른 화면에서는 돌아갈 곳이 없다`() {
        for (screen in Screen.entries) assertNull(Route(screen).back())
    }
}
