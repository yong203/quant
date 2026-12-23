package io.github.yong203.quant.toss

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

@Serializable
class Account(val accountSeq: Long)

/** 앱이 쓰는 토스 REST API. 토큰이 거부되면 재발급하고 한 번만 다시 보낸다. */
class TossClient(private val api: TossApi, private val tokens: TokenManager) {

    suspend fun accounts(): List<Account> = get(ACCOUNTS, ListSerializer(Account.serializer()))

    /** 새 키로 토큰 발급과 조회가 모두 되는지 확인한 뒤 저장한다. */
    suspend fun register(credentials: Credentials) = tokens.replaceCredentials(credentials) { token ->
        api.get(token, ACCOUNTS, ListSerializer(Account.serializer()))
    }

    private suspend fun <T> get(path: String, result: KSerializer<T>): T {
        val token = tokens.token()
        return try {
            api.get(token, path, result)
        } catch (_: TossException.TokenRejected) {
            api.get(tokens.renew(token), path, result)
        }
    }

    private companion object {
        const val ACCOUNTS = "api/v1/accounts"
    }
}
