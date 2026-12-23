package dev.lynkco.probe.domain.model

enum class SignState { SIGNED, NOT_SIGNED, UNKNOWN }

data class SignInfo(val signState: SignState, val continueDays: Int? = null) {
    /** 兼容旧引用：仅 SIGNED 视为已签。 */
    val signedToday: Boolean get() = signState == SignState.SIGNED
}
data class SignReward(val rewardEnergyNumber: Int? = null)
data class TaskArticle(val articleId: String, val title: String = "")

/** 分享状态：未上报 / 已上报待核实 / 观察到积分增加 / 已处理 / 失败 / 结果未知。 */
enum class ShareState { NOT_REPORTED, REPORTED_UNVERIFIED, CONFIRMED, ALREADY_HANDLED, FAILED, UNKNOWN }

data class ShareOutcome(
    val state: ShareState,
    val articleId: String? = null,
    val message: String = "",
    val energyBefore: Int? = null,
    val energyAfter: Int? = null,
    val diff: Int? = null,
)

/** 积分核对：记录接口奖励值、积分前后值和差值三个独立概念。 */
data class EnergyReconcileResult(
    val rewardFromApi: Int? = null,
    val before: Int? = null,
    val after: Int? = null,
    val diff: Int? = null,
    val confirmedIncrease: Boolean = false,
    val note: String = "",
)

object EnergyReconcile {
    /** 任一读取失败则差值未知；差值为零或负数不显示新增奖励。 */
    fun reconcile(before: Int?, after: Int?, rewardFromApi: Int? = null): EnergyReconcileResult {
        if (before == null || after == null) {
            return EnergyReconcileResult(rewardFromApi, before, after, null, false, "积分读取失败，差值未知")
        }
        val diff = after - before
        return EnergyReconcileResult(rewardFromApi, before, after, diff, diff > 0,
            if (diff > 0) "观察到积分增加" else if (diff == 0) "积分未变化" else "积分减少")
    }
}
