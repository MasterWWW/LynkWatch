package dev.lynkco.probe.data.repository

import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.domain.model.PhoneVehicleListResult
import dev.lynkco.probe.domain.repository.PhoneVehicleGateway
import dev.lynkco.probe.domain.repository.PhoneVehicleRefreshResult
import dev.lynkco.probe.domain.repository.PhoneVehicleRepository

/** 手机选车仓库：GRIC 列表 → 自动选车；空列表撤销选择；授权失效清授权并撤选；迟到回复丢弃。 */
class PhoneVehicleRepositoryImpl(
    private val gateway: PhoneVehicleGateway,
    private val session: PhoneVehicleSession,
    private val accountId: () -> String?,
    private val tokenForRequest: suspend () -> LynkCoResult<String>,
    private val deviceId: () -> String?,
) : PhoneVehicleRepository {
    override val vehicles: List<dev.lynkco.probe.domain.model.LynkCoVehicle> get() = session.vehicles()
    override val selected: dev.lynkco.probe.domain.model.LynkCoVehicle? get() = session.selected()
    override val selectedKey: String? get() = session.selectedKey()

    override suspend fun refresh(): PhoneVehicleRefreshResult {
        val account = accountId() ?: return PhoneVehicleRefreshResult.Failed("LOGIN_REQUIRED", "请先登录领克账号")
        val token = when (val t = tokenForRequest()) {
            is LynkCoResult.Ok -> t.value
            is LynkCoResult.Err -> return PhoneVehicleRefreshResult.Failed(t.error.code, t.error.hint)
        }
        val dev = deviceId() ?: ""
        val jwt = when (val a = gateway.authorize(account, token, dev)) {
            is LynkCoResult.Ok -> a.value
            is LynkCoResult.Err -> return PhoneVehicleRefreshResult.Failed(a.error.code, a.error.hint)
        }
        val listed = when (val l = gateway.listVehicles(jwt, dev)) {
            is LynkCoResult.Ok -> l.value
            is LynkCoResult.Err -> return PhoneVehicleRefreshResult.Failed(l.error.code, l.error.hint)
        }
        // 迟到回复：已有其它账号的选择（换号）→ 丢弃；首次取车（尚无账号）允许写入。
        val existingAccount = session.account()
        if (existingAccount != null && existingAccount != account) return PhoneVehicleRefreshResult.Failed("CANCELLED", "登录状态已变化，请重新操作")
        return when (listed) {
            is PhoneVehicleListResult.Ok -> {
                session.setList(account, listed.vehicles)
                val picked = session.autoPick()
                PhoneVehicleRefreshResult.Ready(
                    session.vehicles(), session.selected(),
                    if (picked == null) "列表存在但没有可选车辆" else "已选车 · " + picked.displayName,
                )
            }
            PhoneVehicleListResult.Empty -> {
                session.setList(account, emptyList())
                PhoneVehicleRefreshResult.Ready(emptyList(), null, "没有车辆（空列表）")
            }
            PhoneVehicleListResult.NoValidVehicles -> {
                session.setList(account, emptyList())
                PhoneVehicleRefreshResult.Failed("NO_VALID_VEHICLE", "没有合法车辆")
            }
            is PhoneVehicleListResult.FormatError -> PhoneVehicleRefreshResult.Failed("FORMAT", listed.reason)
            is PhoneVehicleListResult.PermissionDenied -> {
                gateway.clearAuth(account)
                session.revokeSelection()
                PhoneVehicleRefreshResult.Failed(listed.code.ifBlank { "401" }, "权限拒绝，请重新登录")
            }
            is PhoneVehicleListResult.TemporaryError -> PhoneVehicleRefreshResult.Failed("TEMPORARY", listed.message)
        }
    }

    override fun select(vehicleKey: String): Boolean = session.select(vehicleKey)
    override fun revokeSelection() = session.revokeSelection()
}