package io.github.yong203.quant.toss

import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 토스 서버처럼 마지막에 발급한 토큰만 받아 주는 가짜 서버로 확인한다. */
class TossTest {
    private class MemoryStore(@Volatile var saved: Credentials?) : CredentialStore {
        var beforeChange: suspend () -> Unit = {}
        var afterChange: suspend () -> Unit = {}

        override suspend fun load() = saved
        override suspend fun save(credentials: Credentials) = change(credentials)
        override suspend fun delete() = change(null)

        private suspend fun change(value: Credentials?) {
            beforeChange()
            saved = value
            afterChange()
        }
    }

    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val store = MemoryStore(Credentials("id", "secret"))
    private val issuedCount = AtomicInteger()
    private val waits = mutableListOf<Duration>()
    private val paces = CopyOnWriteArrayList<Duration>()
    private var clock = Duration.ZERO

    @Volatile private var validToken = ""
    @Volatile private var tokenReply: (() -> MockResponse)? = null
    @Volatile private var accountsReply: (() -> MockResponse)? = null
    @Volatile private var lastTokenForm = ""

    private lateinit var tokens: TokenManager
    private lateinit var client: TossClient

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/oauth2/token" -> {
                    lastTokenForm = request.body!!.utf8()
                    val count = issuedCount.incrementAndGet()
                    tokenReply?.invoke() ?: run {
                        validToken = "token-$count"
                        reply(200, """{"access_token":"$validToken","token_type":"Bearer","expires_in":86400}""", 100)
                    }
                }
                "/api/v1/accounts" ->
                    if (request.headers["Authorization"] != "Bearer $validToken") {
                        error(401, "token-revoked")
                    } else {
                        accountsReply?.invoke() ?: reply(200, ACCOUNTS)
                    }
                else -> reply(404, "")
            }
        }
        server.start()
        val api = TossApi(server.url("/"), OkHttpClient(), pace = { paces += it }) { waits += it }
        tokens = TokenManager(scope, store, api::issueToken) { clock }
        client = TossClient(api, tokens)
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    @Test
    fun `토큰을 스펙대로 요청하고 계좌를 해석한다`() = runBlocking {
        assertEquals(listOf(1L), client.accounts().map { it.accountSeq })
        assertEquals("grant_type=client_credentials&client_id=id&client_secret=secret", lastTokenForm)
    }

    @Test
    fun `동시에 시작한 요청이 토큰 하나를 함께 쓴다`() = runBlocking {
        accountsTogether(20)
        assertEquals(1, issuedCount.get())
    }

    @Test
    fun `동시에 무효 토큰을 만나도 한 번만 재발급한다`() = runBlocking {
        client.accounts()
        validToken = "issued-elsewhere"
        accountsTogether(20)
        assertEquals(2, issuedCount.get())
    }

    @Test
    fun `늦게 도착한 옛 토큰의 거부로는 재발급하지 않는다`() = runBlocking {
        val old = tokens.token()
        val new = tokens.renew(old)
        assertEquals(new, tokens.renew(old))
        assertEquals(2, issuedCount.get())
    }

    @Test
    fun `동시에 기다린 요청은 발급 실패도 함께 받는다`() = runBlocking {
        tokenReply = { reply(401, """{"error":"invalid_client"}""", 300) }
        val failures = List(10) { async(Dispatchers.Default) { runCatching { client.accounts() } } }.awaitAll()
        assertTrue(failures.all { it.exceptionOrNull() is TossException.InvalidCredentials })
        assertEquals(1, issuedCount.get())
    }

    @Test
    fun `발급 중에 요청이 취소돼도 토큰을 잃지 않는다`() = runBlocking {
        val leaving = launch(Dispatchers.Default) { client.accounts() }
        while (issuedCount.get() == 0) delay(5)
        leaving.cancelAndJoin()
        client.accounts()
        assertEquals(1, issuedCount.get())
    }

    @Test
    fun `만료 시각이 다가오면 미리 재발급한다`() = runBlocking {
        client.accounts()
        clock = 23.hours
        client.accounts()
        assertEquals(1, issuedCount.get())
        clock = 24.hours - 30.seconds
        client.accounts()
        assertEquals(2, issuedCount.get())
    }

    @Test
    fun `재발급한 토큰도 거부되면 되풀이하지 않는다`() = runBlocking {
        accountsReply = { error(401, "invalid-token") }
        assertFailure<TossException.TokenRejected>()
        assertEquals(2, issuedCount.get())
    }

    @Test
    fun `재발급으로 풀리지 않는 401은 재발급하지 않는다`() = runBlocking {
        accountsReply = { error(401, "login-user-not-found") }
        assertEquals("login-user-not-found", assertFailure<TossException.Api>().code)
        assertEquals(1, issuedCount.get())
    }

    @Test
    fun `토큰 발급에서 키 오류와 IP 미등록과 형식 오류를 구분한다`() = runBlocking {
        tokenReply = { reply(401, """{"error":"invalid_client","error_description":"x"}""") }
        assertFailure<TossException.InvalidCredentials>()
        tokenReply = { reply(403, """{"error":"access_denied","error_description":"IP address not allowed"}""") }
        assertFailure<TossException.IpNotAllowed>()
        tokenReply = { reply(400, """{"error":"invalid_request"}""") }
        assertEquals("invalid_request", assertFailure<TossException.Api>().code)
        tokenReply = { error(403, "edge-blocked") }
        assertEquals("edge-blocked", assertFailure<TossException.Api>().code)
    }

    @Test
    fun `REST에서 IP 미등록과 권한 부족과 해석 못 한 오류를 구분한다`() = runBlocking {
        accountsReply = { error(403, "ip-not-allowed") }
        assertFailure<TossException.IpNotAllowed>()
        accountsReply = { error(403, "forbidden") }
        assertEquals("forbidden", assertFailure<TossException.Api>().code)
        accountsReply = { reply(502, "<html>") }
        val failure = assertFailure<TossException.Api>()
        assertEquals(502, failure.status)
        assertNull(failure.code)
    }

    @Test
    fun `연결 실패와 잘못된 성공 응답을 구분하고 예외에 본문을 남기지 않는다`() = runBlocking {
        tokenReply = { reply(200, """{"access_token":"leaked-token"}""") }
        val failure = assertFailure<TossException.UnexpectedResponse>()
        assertFalse(failure.stackTraceToString().contains("leaked-token"))
        server.close()
        assertFailure<TossException.Network>()
        Unit
    }

    @Test
    fun `한도를 넘으면 권장 시간 이상 기다렸다 다시 보낸다`() = runBlocking {
        val replies = ArrayDeque(listOf(rateLimited(3), rateLimited(1), reply(200, ACCOUNTS)))
        accountsReply = { replies.removeFirst() }
        client.accounts()
        assertEquals(listOf(3L, 2L), waits.map { it.inWholeSeconds })
    }

    @Test
    fun `한도 초과가 이어지거나 너무 오래 기다려야 하면 그만둔다`() = runBlocking {
        accountsReply = { rateLimited(1) }
        assertFailure<TossException.RateLimited>()
        assertEquals(listOf(1L, 2L, 4L), waits.map { it.inWholeSeconds })
        waits.clear()
        accountsReply = { rateLimited(60) }
        assertFailure<TossException.RateLimited>()
        assertEquals(emptyList<Duration>(), waits)
    }

    @Test
    fun `오래 멈춘 묶음에는 다음 요청도 기다리지 않고 바로 알린다`() = runBlocking {
        accountsReply = { rateLimited(60) }
        assertFailure<TossException.RateLimited>()
        val sent = server.requestCount
        paces.clear()
        assertFailure<TossException.RateLimited>()
        assertEquals(sent, server.requestCount)
        assertEquals(emptyList<Duration>(), paces.filter { it > 10.seconds })
    }

    @Test
    fun `순서를 기다리는 시간이 길어도 한도 초과로 보지 않는다`() = runBlocking {
        accountsTogether(20)
        assertTrue(paces.max() > 10.seconds)
    }

    @Test
    fun `확인된 키만 저장하고 확인에 쓴 토큰을 이어 쓴다`() = runBlocking {
        client.register(Credentials("new-id", "new-secret"))
        assertEquals("new-id", store.saved?.clientId)
        client.accounts()
        assertEquals(1, issuedCount.get())
    }

    @Test
    fun `새 키 확인에 실패하면 기존 키로 계속 쓴다`() = runBlocking {
        client.accounts()
        accountsReply = { error(500, "maintenance") }
        assertTrue(runCatching { client.register(Credentials("new-id", "x")) }.exceptionOrNull() is TossException.Api)
        assertEquals("id", store.saved?.clientId)
        accountsReply = null
        client.accounts()
        assertTrue(lastTokenForm.contains("client_id=id&"))
    }

    @Test
    fun `키를 확인하는 동안 온 요청은 새 토큰을 쓴다`() = runBlocking {
        client.accounts()
        validToken = "issued-elsewhere"
        val registering = async(Dispatchers.Default) { client.register(Credentials("new-id", "x")) }
        while (issuedCount.get() < 2) delay(5)
        client.accounts()
        registering.await()
        assertEquals(2, issuedCount.get())
    }

    @Test
    fun `키를 지우면 갖고 있던 토큰도 쓰지 않는다`() = runBlocking {
        client.accounts()
        tokens.deleteCredentials()
        assertFailure<TossException.NoCredentials>()
        assertEquals(1, issuedCount.get())
    }

    @Test
    fun `저장 직후 취소돼도 새 키와 새 토큰을 쓴다`() = runBlocking {
        client.accounts()
        cancelDuringStoreChange { client.register(Credentials("new-id", "x")) }
        assertEquals("new-id", store.saved?.clientId)
        assertEquals("token-2", tokens.token())
        assertEquals(2, issuedCount.get())
    }

    @Test
    fun `삭제 중에 취소돼도 키와 토큰이 모두 없어진다`() = runBlocking {
        client.accounts()
        cancelDuringStoreChange { tokens.deleteCredentials() }
        assertNull(store.saved)
        assertFailure<TossException.NoCredentials>()
        assertEquals(1, issuedCount.get())
    }

    @Test
    fun `삭제나 저장이 실패하면 남아 있는 키로 토큰을 다시 발급한다`() = runBlocking {
        client.accounts()
        store.beforeChange = { throw IOException("disk") }
        assertTrue(runCatching { tokens.deleteCredentials() }.exceptionOrNull() is IOException)
        assertEquals("token-2", tokens.token())
        assertTrue(runCatching { client.register(Credentials("new-id", "x")) }.exceptionOrNull() is IOException)
        assertEquals("token-4", tokens.token())
        assertTrue(lastTokenForm.contains("client_id=id&"))
    }

    /** 저장소가 값을 바꾸고 아직 돌아오지 않은 순간에 [action]을 취소한다. */
    private suspend fun cancelDuringStoreChange(action: suspend () -> Unit) {
        val changed = CompletableDeferred<Unit>()
        val proceed = CompletableDeferred<Unit>()
        store.afterChange = {
            changed.complete(Unit)
            proceed.await()
        }
        val job = scope.launch { action() }
        changed.await()
        job.cancel()
        proceed.complete(Unit)
        job.join()
        assertTrue(job.isCancelled)
    }

    private suspend fun accountsTogether(count: Int) =
        List(count) { scope.async { client.accounts() } }.awaitAll()

    private suspend inline fun <reified T : TossException> assertFailure(): T {
        val failure = runCatching { client.accounts() }.exceptionOrNull()
        assertTrue("$failure", failure is T)
        return failure as T
    }

    private fun reply(status: Int, body: String, delayMs: Long = 0) =
        MockResponse.Builder().code(status).body(body).headersDelay(delayMs, TimeUnit.MILLISECONDS).build()

    private fun error(status: Int, code: String) =
        reply(status, """{"error":{"requestId":"r1","code":"$code","message":"문구"}}""")

    private fun rateLimited(retryAfter: Int) =
        error(429, "rate-limit-exceeded").newBuilder().setHeader("Retry-After", retryAfter).build()

    private companion object {
        const val ACCOUNTS =
            """{"result":[{"accountNo":"12345678901","accountSeq":1,"accountType":"BROKERAGE"}]}"""
    }
}
