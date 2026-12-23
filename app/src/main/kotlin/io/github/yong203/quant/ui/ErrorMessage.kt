package io.github.yong203.quant.ui

import io.github.yong203.quant.toss.TossException

fun errorMessage(error: TossException): String = when (error) {
    is TossException.NoCredentials -> "등록된 키가 없습니다."
    is TossException.UnreadableCredentials -> "저장된 키를 읽을 수 없습니다. 키를 다시 등록해 주세요."
    is TossException.InvalidCredentials ->
        "키가 올바르지 않습니다. client_id와 client_secret이 맞는지, 토스증권에서 키가 비활성 상태가 아닌지 확인해 주세요."
    is TossException.IpNotAllowed ->
        "허용되지 않은 IP입니다. 토스증권 WTS의 설정 > Open API > 허용 IP 관리에 지금 쓰는 네트워크의 공인 IP를 등록해 주세요."
    is TossException.TokenRejected -> "토큰이 거부됐습니다. 다른 곳에서 같은 키로 토큰을 발급하고 있지 않은지 확인해 주세요."
    is TossException.RateLimited -> "호출 한도를 넘었습니다. 잠시 후 다시 시도해 주세요."
    is TossException.Network -> "토스 서버에 연결하지 못했습니다. 네트워크를 확인해 주세요."
    is TossException.UnexpectedResponse -> "토스 서버의 응답을 해석하지 못했습니다."
    is TossException.Api -> listOfNotNull(
        error.userMessage ?: "토스 서버가 오류로 응답했습니다.",
        "(HTTP ${error.status}${error.code?.let { ", $it" }.orEmpty()})",
        error.requestId?.let { "요청 ID: $it" },
    ).joinToString(" ")
}
