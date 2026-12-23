package io.github.yong203.quant.toss

import java.io.IOException
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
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

/** 토큰을 받아 요청 하나를 보내고 오류를 [TossException]으로 구분한다. 토큰 관리는 [TokenManager]가 한다. */
class TossApi(
    private val baseUrl: HttpUrl,
    private val http: OkHttpClient,
    private val wait: suspend (Duration) -> Unit = { delay(it) },
) {
    suspend fun issueToken(credentials: Credentials): IssuedToken {
        val form = FormBody.Builder()
            .add("grant_type", "client_credentials")
            .add("client_id", credentials.clientId)
            .add("client_secret", credentials.clientSecret)
            .build()
        val request = Request.Builder().url(url("oauth2/token")).post(form).build()
        val response = send(request, ::tokenError)
        val body = decode(TokenResponse.serializer(), response)
        return IssuedToken(body.accessToken, body.expiresIn.seconds)
    }

    suspend fun <T> get(token: String, path: String, result: KSerializer<T>): T {
        val request = Request.Builder().url(url(path)).header("Authorization", "Bearer $token").build()
        return decode(Envelope.serializer(result), send(request, ::apiError)).result
    }

    private fun url(path: String) = baseUrl.newBuilder().addPathSegments(path).build()

    /** 성공하면 본문을 돌려준다. 429면 서버가 권장한 대기 시간과 지수 백오프 중 긴 쪽만큼 기다렸다 다시 보낸다. */
    private suspend fun send(request: Request, error: (Int, String) -> TossException): String {
        for (attempt in 0..MAX_RETRIES) {
            val reply = execute(request)
            if (reply.status in 200..299) return reply.body
            if (reply.status != 429) throw error(reply.status, reply.body)

            val pause = maxOf(reply.retryAfter ?: Duration.ZERO, (1 shl attempt).seconds)
            if (attempt == MAX_RETRIES || pause > MAX_PAUSE) break
            wait(pause + Random.nextInt(MAX_JITTER_MS).milliseconds)
        }
        throw TossException.RateLimited()
    }

    private suspend fun execute(request: Request): Reply = try {
        runInterruptible(Dispatchers.IO) {
            http.newCall(request).execute().use {
                Reply(it.code, it.header("Retry-After")?.toLongOrNull()?.seconds, it.body.string())
            }
        }
    } catch (e: IOException) {
        currentCoroutineContext().ensureActive()
        throw TossException.Network(e)
    }

    private fun <T> decode(serializer: KSerializer<T>, body: String): T = try {
        json.decodeFromString(serializer, body)
    } catch (e: SerializationException) {
        // 원래 예외 메시지에는 응답 본문(토큰 포함)이 들어가므로 종류만 남긴다.
        throw TossException.UnexpectedResponse(IllegalStateException(e.javaClass.simpleName))
    }

    private fun tokenError(status: Int, body: String): TossException {
        val error = parseOrNull(OAuthError.serializer(), body) ?: return apiError(status, body)
        return when (error.error) {
            "invalid_client" -> TossException.InvalidCredentials()
            "access_denied" -> TossException.IpNotAllowed()
            else -> TossException.Api(status, error.error, error.description, requestId = null)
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
        json.decodeFromString(serializer, body)
    } catch (_: SerializationException) {
        null
    }

    private class Reply(val status: Int, val retryAfter: Duration?, val body: String)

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
        const val MAX_JITTER_MS = 250
        val MAX_PAUSE = 10.seconds
        val json = Json { ignoreUnknownKeys = true }
    }
}
