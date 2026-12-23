package io.github.yong203.quant.toss

/** 토스 API 호출이 실패한 이유. */
sealed class TossException(message: String, cause: Throwable? = null) : Exception(message, cause) {

    /** 등록된 키가 없다. */
    class NoCredentials : TossException("no credentials")

    /** 저장된 키를 복호화할 수 없다. */
    class UnreadableCredentials(cause: Throwable) : TossException("unreadable credentials", cause)

    /** client_id나 client_secret이 틀렸거나 클라이언트가 비활성 상태다. */
    class InvalidCredentials : TossException("invalid credentials")

    /** 허용 IP로 등록되지 않은 곳에서 호출했다. */
    class IpNotAllowed : TossException("ip not allowed")

    /** 토큰이 만료됐거나 무효가 됐다. 재발급하면 풀린다. */
    class TokenRejected(val code: String) : TossException("token rejected: $code")

    /** 기다렸다 다시 시도해도 호출 한도를 넘었다. */
    class RateLimited : TossException("rate limited")

    /** 서버에 닿지 못했거나 응답을 받지 못했다. */
    class Network(cause: Throwable) : TossException("network failure", cause)

    /** 성공 응답이지만 스펙대로 해석할 수 없다. */
    class UnexpectedResponse(cause: Throwable) : TossException("unexpected response", cause)

    /** 그 밖의 오류 응답. 본문을 해석하지 못하면 [code]가 null이다. */
    class Api(
        val status: Int,
        val code: String?,
        val userMessage: String?,
        val requestId: String?,
        val issuingToken: Boolean = false,
    ) : TossException("HTTP $status $code (requestId=$requestId)") {
        fun whileIssuingToken() = Api(status, code, userMessage, requestId, issuingToken = true)
    }

    /** 키나 설정을 바꾸기 전에는 다시 해도 안 되는 오류. 되풀이하면 토큰 발급만 반복한다. */
    val isPermanent: Boolean
        get() = when (this) {
            is NoCredentials, is UnreadableCredentials, is InvalidCredentials, is IpNotAllowed, is TokenRejected -> true
            is Api -> issuingToken && status in 400..499
            is RateLimited, is Network, is UnexpectedResponse -> false
        }
}
