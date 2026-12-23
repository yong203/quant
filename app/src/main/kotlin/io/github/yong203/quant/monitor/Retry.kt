package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.TossException
import io.github.yong203.quant.toss.backoff
import kotlinx.coroutines.delay

/** 성공할 때까지 간격을 늘려 가며 다시 한다. 다시 해도 안 되는 오류면 던져서 세션 전체를 멈춘다. */
internal suspend fun <T> retrying(onFailure: (TossException) -> Unit = {}, action: suspend () -> T): T {
    var failures = 0
    while (true) {
        try {
            return action()
        } catch (e: TossException) {
            if (e.isPermanent) throw e
            onFailure(e)
            delay(backoff(failures++))
        }
    }
}
