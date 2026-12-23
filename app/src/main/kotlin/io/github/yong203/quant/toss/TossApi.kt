package io.github.yong203.quant.toss

import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** 모르는 필드는 무시하고, 빠진 nullable 필드는 null로 읽는다. */
internal val tossJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

class ApiRequest<T>(
    val path: String,
    val group: RateGroup,
    val result: KSerializer<T>,
    val query: Map<String, String> = emptyMap(),
    val accountSeq: Long? = null,
)

/** 토큰을 받아 요청 하나를 보내고 오류를 [TossException]으로 구분한다. 토큰 관리는 [TokenManager]가 한다. */
class TossApi(
    private val baseUrl: HttpUrl,
    private val http: OkHttpClient,
    private val pace: suspend (Duration) -> Unit = { delay(it) },
    private val wait: suspend (Duration) -> Unit = { delay(it) },
) {
    private val pacers = RateGroup.entries.associateWith { Pacer(it.perSecond) }
    private val started = TimeSource.Monotonic.markNow()

    suspend fun issueToken(credentials: Credentials): IssuedToken {
        val form = FormBody.Builder()
            .add("grant_type", "client_credentials")
            .add("client_id", credentials.clientId)
            .add("client_secret", credentials.clientSecret)
            .build()
        val request = Request.Builder().url(url("oauth2/token")).post(form).build()
        val response = send(RateGroup.AUTH, request, ::tokenError)
        val body = decode(TokenResponse.serializer(), response)
        return IssuedToken(body.accessToken, body.expiresIn.seconds)
    }

    suspend fun <T> get(token: String, request: ApiRequest<T>): T {
        val http = Request.Builder().url(url(request.path, request.query)).header("Authorization", "Bearer $token")
        request.accountSeq?.let { http.header("X-Tossinvest-Account", "$it") }
        return decode(Envelope.serializer(request.result), send(request.group, http.build(), ::apiError)).result
    }

    private fun url(path: String, query: Map<String, String> = emptyMap()) = baseUrl.newBuilder()
        .addPathSegments(path)
        .apply { query.forEach { (name, value) -> addQueryParameter(name, value) } }
        .build()

    /**
     * 묶음의 한도에 맞춰 보내고 성공하면 본문을 돌려준다.
     * 429면 서버가 권장한 대기 시간과 지수 백오프 중 긴 쪽만큼 기다렸다 다시 보낸다.
     * 묶음이 429로 [MAX_PAUSE]보다 오래 멈춰 있으면 보내지 않고 바로 알린다.
     */
    private suspend fun send(group: RateGroup, request: Request, error: (Int, String) -> TossException): String {
        val pacer = pacers.getValue(group)
        for (attempt in 0..MAX_RETRIES) {
            pace(pacer.reserve(started.elapsedNow(), MAX_PAUSE) ?: throw TossException.RateLimited())
            val reply = execute(request)
            reply.limit?.let(pacer::limit)
            if (reply.status in 200..299) return reply.body
            if (reply.status != 429) throw error(reply.status, reply.body)

            val pause = backoff(attempt, atLeast = reply.retryAfter ?: Duration.ZERO)
            pacer.hold(started.elapsedNow(), pause)
            if (attempt == MAX_RETRIES || pause > MAX_PAUSE) break
            wait(pause)
        }
        throw TossException.RateLimited()
    }

    private suspend fun execute(request: Request): Reply = try {
        runInterruptible(Dispatchers.IO) {
            http.newCall(request).execute().use {
                Reply(
                    status = it.code,
                    retryAfter = it.header("Retry-After")?.toLongOrNull()?.seconds,
                    limit = it.header("X-RateLimit-Limit")?.toIntOrNull(),
                    body = it.body.string(),
                )
            }
        }
    } catch (e: IOException) {
        currentCoroutineContext().ensureActive()
        throw TossException.Network(e)
    }

    private fun <T> decode(serializer: KSerializer<T>, body: String): T = try {
        tossJson.decodeFromString(serializer, body)
    } catch (e: SerializationException) {
        // 원래 예외 메시지에는 응답 본문(토큰 포함)이 들어가므로 종류만 남긴다.
        throw TossException.UnexpectedResponse(IllegalStateException(e.javaClass.simpleName))
    }

    private fun tokenError(status: Int, body: String): TossException {
        val error = parseOrNull(OAuthError.serializer(), body)
            ?: return apiError(status, body).let { if (it is TossException.Api) it.whileIssuingToken() else it }
        return when (error.error) {
            "invalid_client" -> TossException.InvalidCredentials()
            "access_denied" -> TossException.IpNotAllowed()
            else -> TossException.Api(status, error.error, error.description, requestId = null, issuingToken = true)
        }
    }

    private fun apiError(status: Int, body: String): TossException {
        val error = parseOrNull(ErrorEnvelope.serializer(), body)?.error
        return when (error?.code) {
            "invalid-token", "expired-token", "token-revoked" -> TossException.TokenRejected(error.code)
            "ip-not-allowed" -> TossException.IpNotAllowed()
            else -> TossException.Api(status, error?.code, error?.message?.ifBlank { null }, error?.requestId)
        }
    }

    private fun <T> parseOrNull(serializer: KSerializer<T>, body: String): T? = try {
        tossJson.decodeFromString(serializer, body)
    } catch (_: SerializationException) {
        null
    }

    private class Reply(val status: Int, val retryAfter: Duration?, val limit: Int?, val body: String)

    @Serializable
    private class TokenResponse(
        @SerialName("access_token") val accessToken: String,
        @SerialName("expires_in") val expiresIn: Long,
    )

    @Serializable
    private class OAuthError(
        val error: String,
        @SerialName("error_description") val description: String? = null,
    )

    @Serializable
    private class Envelope<T>(val result: T)

    @Serializable
    private class ErrorEnvelope(val error: ApiError)

    @Serializable
    private class ApiError(val code: String, val message: String? = null, val requestId: String? = null)

    private companion object {
        const val MAX_RETRIES = 3
        val MAX_PAUSE = 10.seconds
    }
}
