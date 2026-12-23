package dev.lynkco.probe.domain.usecase
import dev.lynkco.probe.core.common.LynkCoErrorKind


enum class RequestNature { READ, WRITE }

/**
 * 会话层只对语义只读的请求在 ACCOUNT 错误后补查一次（LynkCoSession.authorized）。
 * 写操作绝不自动重放；写前 tokenForRequest 失败时写入次数为 0。
 */
object RequestPolicy {
    const val READ_ACCOUNT_RETRY_BUDGET = 1
    const val WRITE_ACCOUNT_RETRY_BUDGET = 0

    fun accountRetryBudget(nature: RequestNature): Int =
        if (nature == RequestNature.READ) READ_ACCOUNT_RETRY_BUDGET else WRITE_ACCOUNT_RETRY_BUDGET

    fun canRetryAfterAccount(kind: LynkCoErrorKind, nature: RequestNature): Boolean =
        kind == LynkCoErrorKind.ACCOUNT && nature == RequestNature.READ

    /** 写前取 token 失败（未发出请求）→ 实际写入次数必为 0。 */
    fun writtenWhenTokenUnavailable(): Int = 0
}
