package io.github.yong203.quant.toss

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PacerTest {
    @Test
    fun `한꺼번에 몰려도 어느 1초에도 한도를 넘지 않는다`() {
        val pacer = Pacer(15)
        val starts = List(100) { pacer.reserve(Duration.ZERO, 10.seconds)!! }
        for (start in starts) assertTrue(starts.count { it >= start && it < start + 1.seconds } <= 15)
    }

    @Test
    fun `쉬던 묶음은 바로 보낸다`() {
        val pacer = Pacer(1)
        pacer.reserve(Duration.ZERO, 10.seconds)
        assertEquals(Duration.ZERO, pacer.reserve(5.seconds, 10.seconds)!!)
    }

    @Test
    fun `429를 받으면 뒤따르는 요청도 기다린다`() {
        val pacer = Pacer(10)
        pacer.reserve(Duration.ZERO, 10.seconds)
        pacer.hold(Duration.ZERO, 3.seconds)
        assertEquals(3.seconds, pacer.reserve(Duration.ZERO, 10.seconds)!!)
    }

    @Test
    fun `429로 멈춘 시간이 상한보다 길면 자리를 잡지 않고 줄면 다시 받는다`() {
        val pacer = Pacer(10)
        pacer.hold(Duration.ZERO, 60.seconds)
        assertNull(pacer.reserve(Duration.ZERO, 10.seconds))
        assertEquals(10.seconds, pacer.reserve(50.seconds, 10.seconds))
    }

    @Test
    fun `응답으로 받은 한도를 따른다`() {
        val pacer = Pacer(10)
        pacer.limit(1)
        pacer.reserve(Duration.ZERO, 10.seconds)
        assertTrue(pacer.reserve(Duration.ZERO, 10.seconds)!! >= 1.seconds)
    }
}
