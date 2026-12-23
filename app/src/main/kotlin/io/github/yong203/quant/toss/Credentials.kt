package io.github.yong203.quant.toss

/** 로그에 값이 찍히지 않도록 data class로 만들지 않는다. */
class Credentials(val clientId: String, val clientSecret: String)

interface CredentialStore {
    /** 등록된 키가 없으면 null. 읽을 수 없으면 [TossException.UnreadableCredentials]. */
    suspend fun load(): Credentials?

    suspend fun save(credentials: Credentials)

    suspend fun delete()
}
