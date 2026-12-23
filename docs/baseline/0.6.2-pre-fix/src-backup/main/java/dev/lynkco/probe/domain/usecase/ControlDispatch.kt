package dev.lynkco.probe.domain.usecase

enum class DispatchFailureKind { BUSY_NOT_ACCEPTED, ACCOUNT, TIMEOUT, SECURITY_VERIFICATION, ACCEPTED, MISSING_ID, OTHER }

data class DispatchDecision(val allowRetry: Boolean, val delayMs: Long = 0L)

/**
 * 唯一重试例外：网关明确「已有指令在执行」且明确未受理、无回执编号时，等 6 秒复核后最多追加一次相同写请求。
 * 首发 + 重试共用同一逻辑编号，最多 1 次逻辑下发、2 次 HTTP 写入。
 */
object ControlDispatchPolicy {
    const val BUSY_RETRY_DELAY_MS = 6_000L
    const val MAX_HTTP_WRITES_PER_ORDER = 2

    fun decide(
        kind: DispatchFailureKind,
        httpWritesSoFar: Int,
        contextStillValid: Boolean,
        confirmStillValid: Boolean,
        enabled: Boolean = true,
    ): DispatchDecision {
        if (kind != DispatchFailureKind.BUSY_NOT_ACCEPTED) return DispatchDecision(false)
        if (!enabled || !contextStillValid || !confirmStillValid) return DispatchDecision(false)
        if (httpWritesSoFar >= MAX_HTTP_WRITES_PER_ORDER) return DispatchDecision(false)
        return DispatchDecision(true, BUSY_RETRY_DELAY_MS)
    }
}
