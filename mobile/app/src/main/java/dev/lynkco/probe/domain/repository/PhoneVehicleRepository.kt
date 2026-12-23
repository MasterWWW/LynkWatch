package dev.lynkco.probe.domain.repository

import dev.lynkco.probe.domain.model.LynkCoVehicle
import dev.lynkco.probe.domain.model.PhoneVehicleListResult

/** 手机选车刷新结果（第 6.1.1 节）。 */
sealed interface PhoneVehicleRefreshResult {
    data class Ready(val vehicles: List<LynkCoVehicle>, val selected: LynkCoVehicle?, val message: String) : PhoneVehicleRefreshResult
    data class Failed(val code: String?, val hint: String) : PhoneVehicleRefreshResult
}

/** 手机选车仓库契约。实现位于 data.repository。 */
interface PhoneVehicleRepository {
    val vehicles: List<LynkCoVehicle>
    val selected: LynkCoVehicle?
    val selectedKey: String?
    /** 登录成功后自动取车 / 恢复会话后按需刷新：GRIC 列表 → 自动选车（上次有效→默认→首辆）。 */
    suspend fun refresh(): PhoneVehicleRefreshResult
    /** 手动切车只接受当前列表成员；切换后清理关联缓存/预约/确认状态。 */
    fun select(vehicleKey: String): Boolean
    /** 授权失效：撤销选择。 */
    fun revokeSelection()
}
