package io.github.yong203.quant.toss

import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** 토스가 호출 한도를 함께 세는 API 묶음과 초당 한도. */
enum class RateGroup(val perSecond: Int) {
    AUTH(5),
    ACCOUNT(1),
    ASSET(5),
    STOCK_ALL(1),
    STOCK_TRADING_TREND(10),
    MARKET_INFO(3),
    MARKET_DATA(15),
    MARKET_DATA_CHART(20),
    MARKET_INDICATOR(10),
    MARKET_INDICATOR_CHART(5),
}

/** 한 묶음의 요청을 한도에 맞춰 고르게 띄운다. 시각은 부르는 쪽의 단조 시계다. */
class Pacer(perSecond: Int) {
    private var interval = intervalOf(perSecond)
    private var next = Duration.ZERO
    private var heldUntil = Duration.ZERO

    /**
     * 다음 자리를 잡고 그때까지 기다릴 시간을 돌려준다.
     * 429로 멈춘 시간이 [maxHold]보다 길게 남았으면 자리를 잡지 않고 null을 돌려준다. 순서를 기다리는 시간은 따지지 않는다.
     */
    @Synchronized
    fun reserve(now: Duration, maxHold: Duration): Duration? {
        if (heldUntil - now > maxHold) return null
        val start = maxOf(now, next, heldUntil)
        next = start + interval
        return start - now
    }

    /** 429를 받으면 같은 묶음의 다른 요청도 함께 멈춘다. */
    @Synchronized
    fun hold(now: Duration, pause: Duration) {
        heldUntil = maxOf(heldUntil, now + pause)
    }

    /** 한도는 예고 없이 바뀔 수 있어 응답 헤더의 값을 따른다. */
    @Synchronized
    fun limit(perSecond: Int) {
        if (perSecond > 0) interval = intervalOf(perSecond)
    }

    private fun intervalOf(perSecond: Int) = 1.seconds * MARGIN / perSecond

    private companion object {
        const val MARGIN = 1.05
    }
}

private const val MAX_JITTER_MS = 250
private val MAX_BACKOFF = 30.seconds

/** 1초, 2초, 4초…로 늘어나는 대기 시간에 무작위 값을 조금 더한다. */
fun backoff(attempt: Int, atLeast: Duration = Duration.ZERO): Duration =
    maxOf(minOf((1 shl attempt.coerceAtMost(5)).seconds, MAX_BACKOFF), atLeast) +
        Random.nextInt(MAX_JITTER_MS).milliseconds
