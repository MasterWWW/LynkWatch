package dev.lynkco.probe.domain.repository

import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.domain.model.SignInfo
import dev.lynkco.probe.domain.model.SignReward
import dev.lynkco.probe.domain.model.TaskArticle

/** 分享上报的判定结果（第 6.2 节）：区分正常成功、后端幂等提示、活动已结束与结果未知。 */
sealed interface ShareReportOutcome {
    data object Reported : ShareReportOutcome
    data object Idempotent : ShareReportOutcome
    data object Ended : ShareReportOutcome
    data object Unknown : ShareReportOutcome
}

/** 领克任务接口（签到/分享/积分）的领域契约。实现位于 data.remote.lynkco。 */
interface TaskGateway {
    suspend fun querySignInfo(deviceId: String, token: String): LynkCoResult<SignInfo>
    suspend fun doSign(deviceId: String, token: String): LynkCoResult<SignReward>
    suspend fun getEnergy(deviceId: String, token: String): LynkCoResult<Int>
    suspend fun getLatestArticle(deviceId: String, token: String): LynkCoResult<TaskArticle?>
    suspend fun getShareCode(deviceId: String, token: String, articleId: String): LynkCoResult<String>
    suspend fun shareReporting(deviceId: String, token: String, shareCode: String, articleId: String): LynkCoResult<ShareReportOutcome>
}

