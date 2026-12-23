package io.github.yong203.quant

import io.github.yong203.quant.toss.CredentialStore
import io.github.yong203.quant.toss.Credentials
import io.github.yong203.quant.toss.TokenManager
import io.github.yong203.quant.toss.TossApi
import io.github.yong203.quant.toss.TossClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** REST와 웹소켓이 같은 토큰을 검사하는 가짜 토스 서버. 마지막에 발급한 토큰만 받아 준다. */
class FakeToss : AutoCloseable {
    /** 웹소켓 연결 하나와 그 연결로 받은 메시지. */
    class Socket(val token: String?) {
        val received = CopyOnWriteArrayList<String>()
        @Volatile var closed = false
        @Volatile lateinit var socket: WebSocket
        fun send(text: String) = socket.send(text)
        val declarations get() = received.filter { it.startsWith("[") }
    }

    private class MemoryStore : CredentialStore {
        override suspend fun load() = Credentials("id", "secret")
        override suspend fun save(credentials: Credentials) = Unit
        override suspend fun delete() = Unit
    }

    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val http = OkHttpClient()
    val issued = AtomicInteger()
    val requests = CopyOnWriteArrayList<String>()
    val sockets = CopyOnWriteArrayList<Socket>()
    val replies = ConcurrentHashMap<String, (RecordedRequest) -> MockResponse>()

    @Volatile var validToken = ""
    @Volatile var tokenReply: (() -> MockResponse)? = null
    @Volatile var handshakeStatus: Int? = null
    @Volatile var acknowledge: (Socket, String) -> Unit = { socket, _ ->
        socket.send("""{"type":"subscriptions","subscribed":[],"rejected":[]}""")
    }
    @Volatile var answerPing = true

    val tokens: TokenManager
    val client: TossClient
    val socketUrl: String

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                if (path == "/oauth2/token") {
                    val count = issued.incrementAndGet()
                    return tokenReply?.invoke() ?: run {
                        validToken = "token-$count"
                        json("""{"access_token":"$validToken","token_type":"Bearer","expires_in":86400}""")
                    }
                }
                requests += path
                val token = request.headers["Authorization"]?.removePrefix("Bearer ")
                if (path == "/ws/v1") {
                    return when {
                        handshakeStatus != null -> json("{}", handshakeStatus!!)
                        token != validToken -> json("{}", 401)
                        else -> MockResponse.Builder().webSocketUpgrade(listener(Socket(token))).build()
                    }
                }
                if (token != validToken) return json("""{"error":{"code":"token-revoked"}}""", 401)
                return replies[path]?.invoke(request) ?: json("""{"error":{"code":"internal-error"}}""", 500)
            }
        }
        server.start()
        val api = TossApi(server.url("/"), http, pace = {})
        tokens = TokenManager(scope, MemoryStore(), api::issueToken) { Duration.ZERO }
        client = TossClient(api, tokens)
        socketUrl = server.url("/ws/v1").toString()
    }

    private fun listener(record: Socket) = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            record.socket = webSocket
            sockets += record
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            record.received += text
            if (text == "PING") {
                if (answerPing) record.send("""{"type":"pong"}""")
            } else {
                acknowledge(record, text)
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            record.closed = true
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            record.closed = true
        }
    }

    override fun close() {
        scope.cancel()
        http.dispatcher.cancelAll()
        server.close()
    }
}

fun json(body: String, status: Int = 200): MockResponse = MockResponse.Builder().code(status).body(body).build()

suspend fun eventually(what: String = "condition", condition: () -> Boolean) = try {
    withTimeout(10_000) { while (!condition()) delay(5) }
} catch (e: kotlinx.coroutines.TimeoutCancellationException) {
    throw AssertionError("timed out: $what", e)
}

fun candle(time: String, close: String, high: String = close, low: String = close, volume: String = "1") =
    """{"timestamp":"$time","openPrice":"$close","highPrice":"$high","lowPrice":"$low","closePrice":"$close",
        "volume":"$volume"}"""

fun candlePage(candles: List<String>, nextBefore: String? = null) =
    """{"candles":${candles.joinToString(",", "[", "]")},"nextBefore":${nextBefore?.let { "\"$it\"" }}}"""
