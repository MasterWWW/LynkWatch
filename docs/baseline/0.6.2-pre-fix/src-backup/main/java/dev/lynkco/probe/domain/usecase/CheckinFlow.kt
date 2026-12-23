package dev.lynkco.probe.domain.usecase
import dev.lynkco.probe.domain.model.EnergyReconcile
import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.data.remote.lynkco.LynkCoTaskApi


data class CheckinOutcome(
    val ok: Boolean,
    val already: Boolean = false,
    val message: String = "",
    val reward: Int? = null,
    val before: Int? = null,
    val after: Int? = null,
    val diff: Int? = null,
)

/** 签到流程（6.2）：状态未知不盲签；已签直接返回；未签只提交一次；3 秒后补拉一次积分。 */
class CheckinFlow(
    private val api: LynkCoTaskApi,
    private val sleep: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
) {
    suspend fun run(deviceId: String, token: String): CheckinOutcome {
        val info = api.querySignInfo(deviceId, token)
        if (info is LynkCoResult.Err) return CheckinOutcome(false, message = "签到状态查询失败")
        val value = (info as LynkCoResult.Ok).value
        if (value.signedToday) return CheckinOutcome(true, already = true, message = "今日已签到")
        val before = (api.getEnergy(deviceId, token) as? LynkCoResult.Ok)?.value
        val sign = api.doSign(deviceId, token)
        if (sign is LynkCoResult.Err) return CheckinOutcome(false, message = sign.error.hint, before = before)
        sleep(3000)
        val after = (api.getEnergy(deviceId, token) as? LynkCoResult.Ok)?.value
        val rec = EnergyReconcile.reconcile(before, after, (sign as LynkCoResult.Ok).value.rewardEnergyNumber)
        return CheckinOutcome(true, reward = rec.rewardFromApi, before = rec.before, after = rec.after, diff = rec.diff)
    }
}
