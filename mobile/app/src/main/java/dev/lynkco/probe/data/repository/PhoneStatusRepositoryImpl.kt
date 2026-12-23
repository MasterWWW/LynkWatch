package dev.lynkco.probe.data.repository

import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.domain.model.VehicleStatusRichParser
import dev.lynkco.probe.domain.repository.GatewayErrorKind
import dev.lynkco.probe.domain.repository.GatewayQueryResult
import dev.lynkco.probe.domain.repository.PhoneStatusGateway
import dev.lynkco.probe.domain.repository.PhoneStatusRefreshResult
import dev.lynkco.probe.domain.repository.PhoneStatusRepository
import org.json.JSONObject

/**
 * 手机车况仓库（第 6.3/6.6/7 节）：查询前抓快照，回包前复核账号/车辆/代际；
 * 错车、空快照、仅非法字段不判成功、不写缓存；同车网络故障才回显旧值（带原采样时间）。
 */
class PhoneStatusRepositoryImpl(
    private val gateway: PhoneStatusGateway,
    private val cache: PhoneStatusCache,
    private val vehicleSession: PhoneVehicleSession,
    private val accountId: () -> String?,
    private val sessionVersion: () -> Long,
    private val tokenForRequest: suspend () -> LynkCoResult<String>,
    private val deviceId: () -> String?,
    private val clock: () -> Long = System::currentTimeMillis,
) : PhoneStatusRepository {
    override suspend fun refresh(): PhoneStatusRefreshResult {
        val account = accountId() ?: return PhoneStatusRefreshResult.Fail("LOGIN_REQUIRED", "请先登录领克账号")
        val snap = vehicleSession.snapshot(sessionVersion())
            ?: return PhoneStatusRefreshResult.Fail("VEHICLE_REQUIRED", "请先在「设置 → 手机车辆」选择车辆")
        val vin = vehicleSession.selected()?.vin ?: return PhoneStatusRefreshResult.Fail("VEHICLE_REQUIRED", "未选车")
        val token = when (val t = tokenForRequest()) {
            is LynkCoResult.Ok -> t.value
            is LynkCoResult.Err -> return PhoneStatusRefreshResult.Fail(t.error.code, t.error.hint)
        }
        val dev = deviceId() ?: ""
        val r = gateway.queryState(vin, token, dev)
        // 迟到回复：切车/换号/代际变化 → 丢弃，不写缓存。
        if (!vehicleSession.stillCurrent(snap, sessionVersion()))
            return PhoneStatusRefreshResult.Fail("CANCELLED", "车辆或登录状态已变化，已丢弃结果")
        return when (r) {
            is GatewayQueryResult.Ok -> {
                val rich = VehicleStatusRichParser.parse(r.data ?: JSONObject(), clock(), vin)
                if (!rich.hasSnapshot) return PhoneStatusRefreshResult.Fail("EMPTY_SNAPSHOT", "没有可用的车况快照")
                cache.put(account, snap.vehicleKey, rich)
                PhoneStatusRefreshResult.Ok(rich)
            }
            is GatewayQueryResult.Fail -> when (r.kind) {
                GatewayErrorKind.NETWORK, GatewayErrorKind.TIMEOUT -> {
                    val c = cache.get(account, snap.vehicleKey)
                    if (c != null) PhoneStatusRefreshResult.Stale(c, "网络不可用，显示旧值")
                    else PhoneStatusRefreshResult.Fail(r.code, r.hint)
                }
                GatewayErrorKind.ACCOUNT -> PhoneStatusRefreshResult.Fail("ACCOUNT", "登录已失效，请重新登录")
                else -> PhoneStatusRefreshResult.Fail(r.code, r.hint)
            }
        }
    }

    override fun cached(): dev.lynkco.probe.domain.model.VehicleStatusRich? {
        val a = accountId() ?: return null
        val v = vehicleSession.selectedKey() ?: return null
        return cache.get(a, v)
    }

    override fun clearVehicle(accountId: String, vehicleKey: String) = cache.clearVehicle(accountId, vehicleKey)
    override fun clearAccount(accountId: String) = cache.clearAccount(accountId)
}
