package dev.lynkco.probe.domain.repository

import dev.lynkco.probe.domain.model.VehicleStatusRich

/** 手机车况查询结果：区分成功、错车/空快照、授权失效与网络/协议失败。 */
sealed interface PhoneStatusRefreshResult {
    data class Ok(val status: VehicleStatusRich) : PhoneStatusRefreshResult
    data class Stale(val status: VehicleStatusRich, val reason: String) : PhoneStatusRefreshResult
    data class Fail(val code: String?, val hint: String) : PhoneStatusRefreshResult
}

/** 手机车况仓库契约（第 6.3/6.6 节）。实现位于 data.repository。 */
interface PhoneStatusRepository {
    /** 查询 + 解析 + 错车/空快照校验 + 同上下文缓存提交。 */
    suspend fun refresh(): PhoneStatusRefreshResult
    /** 同车网络故障/超时时展示旧值（带原采样时间）；错车/撤权/协议错误不回显。 */
    fun cached(): VehicleStatusRich?
    fun clearVehicle(accountId: String, vehicleKey: String)
    fun clearAccount(accountId: String)
}
