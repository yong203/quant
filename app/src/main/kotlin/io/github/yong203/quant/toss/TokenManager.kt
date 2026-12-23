package io.github.yong203.quant.toss

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class IssuedToken(val value: String, val lifetime: Duration)

/**
 * 앱 전체가 함께 쓰는 토큰 하나를 관리한다.
 * 클라이언트당 토큰이 하나만 유효하므로 발급은 모두 여기를 거치고 한 번에 하나만 진행한다.
 *
 * @param scope 발급을 실행할 앱 수명의 범위. 기다리던 화면이 사라져도 발급 결과를 잃지 않는다.
 * @param now 절전 중에도 흐르는 단조 시계.
 */
class TokenManager(
    private val scope: CoroutineScope,
    private val store: CredentialStore,
    private val issue: suspend (Credentials) -> IssuedToken,
    private val now: () -> Duration,
) {
    private class Held(val value: String, val expiresAt: Duration)

    private val issuing = Mutex()
    private val lock = Any()
    private var held: Held? = null
    private var pending: Deferred<String>? = null

    suspend fun token(): String = obtain(rejected = null)

    /** 서버가 [rejected]를 거부했을 때 부른다. 그사이 다른 요청이 재발급했으면 그 토큰을 돌려준다. */
    suspend fun renew(rejected: String): String = obtain(rejected)

    /** [verify]까지 통과한 키만 저장한다. 실패하면 기존 키가 그대로 남는다. */
    suspend fun replaceCredentials(credentials: Credentials, verify: suspend (token: String) -> Unit) {
        issuing.withLock {
            val issued = issue(credentials)
            verify(issued.value)
            changeStore {
                store.save(credentials)
                hold(issued)
            }
        }
    }

    suspend fun deleteCredentials() {
        issuing.withLock {
            changeStore { store.delete() }
        }
    }

    /**
     * 저장된 키와 메모리의 토큰이 어긋나지 않게 한다. 토큰을 먼저 버려 [change]가 실패하면 저장된 키로 다시 발급하고,
     * 시작한 뒤에는 취소돼도 끝까지 마친다.
     */
    private suspend fun changeStore(change: suspend () -> Unit) = withContext(NonCancellable) {
        synchronized(lock) { held = null }
        change()
    }

    private suspend fun obtain(rejected: String?): String {
        val job = synchronized(lock) {
            usable(rejected)?.let { return it }
            pending?.takeIf { it.isActive } ?: scope.async { issueUnlessReplaced(rejected) }.also { pending = it }
        }
        return job.await()
    }

    private suspend fun issueUnlessReplaced(rejected: String?): String = issuing.withLock {
        synchronized(lock) { usable(rejected) }?.let { return it }
        val issued = issue(store.load() ?: throw TossException.NoCredentials())
        hold(issued)
        issued.value
    }

    private fun usable(rejected: String?): String? =
        held?.takeIf { it.value != rejected && now() < it.expiresAt }?.value

    private fun hold(issued: IssuedToken) = synchronized(lock) {
        held = Held(issued.value, now() + issued.lifetime - EXPIRY_MARGIN)
    }

    private companion object {
        val EXPIRY_MARGIN = 1.minutes
    }
}
