package io.github.yong203.quant.toss

import io.github.yong203.quant.FakeToss
import io.github.yong203.quant.eventually
import io.github.yong203.quant.json
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TradeStreamTest {
    private val server = FakeToss()
    private val stocks = MutableStateFlow(mapOf("005930" to Country.KR, "AAPL" to Country.US))
    private val trades = CopyOnWriteArrayList<TradeStream.Trade>()
    private val failure = CompletableDeferred<TossException>()

    @After
    fun tearDown() = server.close()

    @Test
    fun `시장별로 구독을 선언하고 체결을 전달한다`() = running { stream ->
        eventually { stream.state.value is TradeStream.State.Subscribed }
        val socket = server.sockets.single()
        assertEquals(
            """[{"type":"trade:kr","codes":["005930"]},{"type":"trade:us","codes":["AAPL"]}]""",
            socket.declarations.single(),
        )
        socket.send(TRADE)
        eventually { trades.isNotEmpty() }
        assertEquals("AAPL" to "243.26", trades.single().symbol to trades.single().price.toString())
    }

    @Test
    fun `종목이 바뀌면 같은 연결에서 전체를 다시 선언한다`() = running { stream ->
        eventually { stream.state.value is TradeStream.State.Subscribed }
        stocks.value = mapOf("AAPL" to Country.US)
        eventually { server.sockets.single().declarations.size == 2 }
        assertEquals("""[{"type":"trade:us","codes":["AAPL"]}]""", server.sockets.single().declarations.last())
    }

    @Test
    fun `끊기면 이전 소켓을 닫고 같은 토큰으로 다시 구독한다`() = running { stream ->
        eventually { stream.state.value is TradeStream.State.Subscribed }
        server.sockets.single().send("""{"type":"error","error":{"code":"server-shutdown","message":""}}""")
        eventually { server.sockets.size == 2 && server.sockets[1].declarations.isNotEmpty() }
        eventually { server.sockets[0].closed }
        assertEquals(1, server.issued.get())
    }

    @Test
    fun `토큰이 폐기되면 새 토큰으로 다시 연결한다`() = running { stream ->
        eventually { stream.state.value is TradeStream.State.Subscribed }
        server.validToken = "issued-elsewhere"
        server.sockets.single().send("""{"type":"error","error":{"code":"auth-revoked","message":""}}""")
        eventually { server.sockets.size == 2 }
        assertEquals(listOf("token-1", "token-2"), server.sockets.map { it.token })
    }

    @Test
    fun `REST가 이미 재발급했으면 그 토큰으로 연결하고 또 발급하지 않는다`() = running { stream ->
        eventually { stream.state.value is TradeStream.State.Subscribed }
        server.tokens.renew("token-1")
        server.sockets.single().send("""{"type":"error","error":{"code":"auth-revoked","message":""}}""")
        eventually { server.sockets.size == 2 }
        assertEquals("token-2", server.sockets[1].token)
        assertEquals(2, server.issued.get())
    }

    @Test
    fun `새 토큰도 거듭 거부되면 재발급을 멈춘다`() {
        server.handshakeStatus = 401
        running {
            assertTrue(withTimeout(5_000) { failure.await() } is TossException.TokenRejected)
            assertEquals(3, server.issued.get())
        }
    }

    @Test
    fun `IP 미등록이면 다시 연결하지 않는다`() {
        server.handshakeStatus = 403
        running {
            assertTrue(withTimeout(5_000) { failure.await() } is TossException.IpNotAllowed)
            assertEquals(1, server.requests.size)
        }
    }

    @Test
    fun `키가 틀리면 토큰 발급을 되풀이하지 않는다`() {
        server.tokenReply = { json("""{"error":"invalid_client"}""", 401) }
        running {
            assertTrue(withTimeout(5_000) { failure.await() } is TossException.InvalidCredentials)
            assertEquals(1, server.issued.get())
        }
    }

    @Test
    fun `서버 오류로 연결하지 못하면 다시 시도한다`() {
        server.handshakeStatus = 503
        running { stream ->
            eventually { server.requests.size >= 3 }
            server.handshakeStatus = null
            eventually { stream.state.value is TradeStream.State.Subscribed }
            assertEquals(1, server.issued.get())
        }
    }

    @Test
    fun `PING에 답이 없으면 끊긴 것으로 보고 다시 연결한다`() {
        server.answerPing = false
        running(TradeStream.Timing(ping = 100.milliseconds, reply = 100.milliseconds, retry = { 10.milliseconds })) {
            eventually { server.sockets.size >= 2 }
            assertTrue("PING" in server.sockets[0].received)
        }
    }

    @Test
    fun `PING에 답이 오면 연결을 유지한다`() =
        running(TradeStream.Timing(ping = 50.milliseconds, reply = 500.milliseconds, retry = { 10.milliseconds })) {
            eventually { server.sockets.firstOrNull()?.received.orEmpty().count { it == "PING" } >= 15 }
            assertEquals(1, server.sockets.size)
        }

    @Test
    fun `거부된 종목은 다시 선언하지 않는다`() {
        server.acknowledge = { socket, _ ->
            socket.send(
                """{"type":"subscriptions","subscribed":["trade:us:AAPL"],
                   "rejected":[{"target":"trade:kr:005930","code":"stock-not-found","message":""}]}""",
            )
        }
        running { stream ->
            eventually { stream.rejected.value == setOf("005930") }
            stocks.value += "TSLA" to Country.US
            eventually { server.sockets.single().declarations.size == 2 }
            assertEquals(
                """[{"type":"trade:us","codes":["AAPL","TSLA"]}]""",
                server.sockets.single().declarations.last(),
            )
        }
    }

    @Test
    fun `선언 전체가 거부되면 알린다`() {
        server.acknowledge = { socket, _ -> socket.send("""{"type":"error","error":{"code":"no-codes","message":""}}""") }
        running { stream -> eventually { stream.state.value == TradeStream.State.Refused("no-codes") } }
    }

    @Test
    fun `종목이 없으면 연결하지 않고 생기면 연결한다`() {
        stocks.value = emptyMap()
        running { stream ->
            eventually { stream.state.value == TradeStream.State.Idle }
            assertTrue(server.requests.isEmpty())
            stocks.value = mapOf("AAPL" to Country.US)
            eventually { stream.state.value is TradeStream.State.Subscribed }
        }
    }

    @Test
    fun `취소하면 소켓을 닫는다`() = runBlocking {
        val stream = TradeStream(server.socketUrl, server.http, server.tokens, FAST)
        val job = start(stream)
        eventually { stream.state.value is TradeStream.State.Subscribed }
        job.cancelAndJoin()
        eventually { server.sockets.single().closed }
        assertEquals(TradeStream.State.Connecting, stream.state.value)
    }

    private fun running(timing: TradeStream.Timing = FAST, check: suspend (TradeStream) -> Unit) = runBlocking {
        val stream = TradeStream(server.socketUrl, server.http, server.tokens, timing)
        val job = start(stream)
        try {
            check(stream)
        } finally {
            job.cancelAndJoin()
        }
    }

    private fun CoroutineScope.start(stream: TradeStream): Job = launch {
        try {
            stream.run(stocks) { trades += it }
        } catch (e: TossException) {
            failure.complete(e)
        }
    }

    private companion object {
        val FAST = TradeStream.Timing(ping = 1.minutes, declareInterval = 10.milliseconds, retry = { 10.milliseconds })
        const val TRADE =
            """{"type":"message","topic":"trade:us:AAPL","data":{"price":"243.26","volume":"8",
               "timestamp":"2026-06-18T23:30:00.000+09:00","currency":"USD"}}"""
    }
}
