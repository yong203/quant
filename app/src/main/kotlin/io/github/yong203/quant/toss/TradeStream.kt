package io.github.yong203.quant.toss

import java.math.BigDecimal
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** 실시간 체결 웹소켓. 끊기면 다시 연결하고 구독을 다시 선언한다. */
class TradeStream(
    private val url: String,
    private val http: OkHttpClient,
    private val tokens: TokenManager,
    private val timing: Timing = Timing(),
) {
    class Timing(
        val ping: Duration = 60.seconds,
        val reply: Duration = 10.seconds,
        val declareInterval: Duration = 300.milliseconds,
        /** 이만큼 유지된 연결이 끊기면 앞선 실패는 잊는다. */
        val stable: Duration = 60.seconds,
        val retry: (Int) -> Duration = { backoff(it) },
    )

    sealed interface State {
        /** 구독할 종목이 없어 연결하지 않는다. */
        data object Idle : State
        data object Connecting : State

        /** 구독이 확정됐다. 확정될 때마다 [ack]가 바뀐다. */
        data class Subscribed(val ack: Int) : State

        /** 연결은 됐지만 서버가 구독 선언 전체를 거부했다. */
        data class Refused(val code: String) : State
        data object Disconnected : State
    }

    class Trade(val symbol: String, val price: BigDecimal, val time: Instant)

    private val _state = MutableStateFlow<State>(State.Connecting)
    val state: StateFlow<State> = _state.asStateFlow()

    /** 서버가 구독을 거부한 종목. 다시 선언해도 거부되므로 선언에서 뺀다. */
    private val _rejected = MutableStateFlow<Set<String>>(emptySet())
    val rejected: StateFlow<Set<String>> = _rejected.asStateFlow()

    private var acks = 0

    /** 취소될 때까지 연결을 유지한다. 다시 해도 안 되는 오류면 [TossException]을 던진다. */
    suspend fun run(stocks: StateFlow<Map<String, Country>>, onTrade: (Trade) -> Unit): Nothing {
        var rejectedToken: String? = null
        var failures = 0
        var rejections = 0
        try {
            while (true) {
                if (stocks.value.isEmpty()) {
                    _state.value = State.Idle
                    stocks.first { it.isNotEmpty() }
                }
                _state.value = State.Connecting
                val started = TimeSource.Monotonic.markNow()
                val token = try {
                    rejectedToken?.let { tokens.renew(it) } ?: tokens.token()
                } catch (e: TossException) {
                    if (e.isPermanent) throw e
                    null
                }
                val end = token?.let { connect(it, stocks, onTrade) }
                _state.value = State.Disconnected

                if (started.elapsedNow() >= timing.stable) {
                    failures = 0
                    rejections = 0
                }
                when (end) {
                    End.IP_NOT_ALLOWED -> throw TossException.IpNotAllowed()
                    End.TOKEN_REJECTED -> {
                        rejectedToken = token
                        if (++rejections >= MAX_REJECTIONS) throw TossException.TokenRejected("websocket")
                    }
                    End.LOST, null -> Unit
                }
                delay(timing.retry(failures++))
            }
        } finally {
            _state.value = State.Connecting
        }
    }

    private enum class End { LOST, TOKEN_REJECTED, IP_NOT_ALLOWED }

    private sealed interface Event {
        data object Opened : Event
        class Text(val text: String) : Event
        class Closed(val end: End) : Event
    }

    /** 연결이 끝날 때까지 기다리고 이유를 돌려준다. 돌아올 때 소켓은 닫혀 있다. */
    private suspend fun connect(
        token: String,
        stocks: StateFlow<Map<String, Country>>,
        onTrade: (Trade) -> Unit,
    ): End = coroutineScope {
        val events = Channel<Event>(Channel.UNLIMITED)
        val request = Request.Builder().url(url).header("Authorization", "Bearer $token").build()
        val socket = http.newWebSocket(request, Listener(events))
        try {
            val connection = Connection(this, socket, events, stocks, onTrade)
            var end: End? = null
            while (end == null) end = connection.handle(events.receive())
            end
        } finally {
            socket.cancel()
            coroutineContext.cancelChildren()
        }
    }

    private inner class Connection(
        private val scope: CoroutineScope,
        private val socket: WebSocket,
        private val events: Channel<Event>,
        private val stocks: StateFlow<Map<String, Country>>,
        private val onTrade: (Trade) -> Unit,
    ) {
        private val declarations = Channel<Unit>(Channel.CONFLATED)
        private var received = 0

        fun handle(event: Event): End? = when (event) {
            Event.Opened -> null.also { start() }
            is Event.Closed -> event.end
            is Event.Text -> {
                received++
                try {
                    handle(tossJson.decodeFromString(Frame.serializer(), event.text))
                } catch (_: SerializationException) {
                    End.LOST
                }
            }
        }

        private fun start() {
            scope.launch { stocks.collect { declarations.send(Unit) } }
            scope.launch {
                for (request in declarations) {
                    send(declaration(stocks.value - rejected.value))
                    delay(timing.declareInterval)
                }
            }
            scope.launch {
                while (true) {
                    delay(timing.ping)
                    send("PING")
                }
            }
        }

        /** 보낸 뒤 서버가 아무것도 보내지 않으면 끊긴 것으로 본다. */
        private fun send(text: String) {
            val before = received
            socket.send(text)
            scope.launch {
                delay(timing.reply)
                if (received == before) events.send(Event.Closed(End.LOST))
            }
        }

        private fun handle(frame: Frame): End? {
            when (frame.type) {
                "message" -> {
                    val trade = frame.data ?: throw SerializationException("trade without data")
                    val symbol = frame.topic.orEmpty().substringAfterLast(':')
                    onTrade(Trade(symbol, trade.price, trade.timestamp.toInstant()))
                }
                "subscriptions" -> {
                    _rejected.update { old -> old + frame.rejected.map { it.target.substringAfterLast(':') } }
                    _state.value = State.Subscribed(++acks)
                }
                "error" -> return refused(frame.error?.code ?: throw SerializationException("error without code"))
            }
            return null
        }

        private fun refused(code: String): End? {
            when (code) {
                "auth-revoked" -> return End.TOKEN_REJECTED
                "server-shutdown", "internal-error" -> return End.LOST
                "rate-limit-exceeded" -> scope.launch {
                    delay(1.seconds)
                    declarations.send(Unit)
                }
                else -> _state.value = State.Refused(code)
            }
            return null
        }
    }

    private class Listener(private val events: Channel<Event>) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            events.trySend(Event.Opened)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            events.trySend(Event.Text(text))
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            events.trySend(Event.Closed(End.LOST))
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            val end = when (response?.code) {
                401 -> End.TOKEN_REJECTED
                403 -> End.IP_NOT_ALLOWED
                else -> End.LOST
            }
            events.trySend(Event.Closed(end))
        }
    }

    @Serializable
    private class Frame(
        val type: String,
        val topic: String?,
        val data: TradeData?,
        val error: Error?,
        val rejected: List<Rejection> = emptyList(),
    )

    @Serializable
    private class TradeData(val price: Decimal, val timestamp: Time)

    @Serializable
    private class Error(val code: String)

    @Serializable
    private class Rejection(val target: String)

    private companion object {
        const val MAX_REJECTIONS = 3

        /** 배열 하나가 구독 전체다. 종목이 없는 시장은 넣지 않는다. */
        fun declaration(stocks: Map<String, Country>): String = buildJsonArray {
            for ((country, entries) in stocks.entries.groupBy { it.value }) {
                addJsonObject {
                    put("type", "trade:${country.name.lowercase()}")
                    putJsonArray("codes") { entries.forEach { add(it.key) } }
                }
            }
        }.toString()
    }
}
