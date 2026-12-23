package dev.lynkco.probe.data.watch
import dev.lynkco.probe.data.remote.gric.VehicleStatusParser
import dev.lynkco.probe.data.repository.LynkCoSessionState
import dev.lynkco.probe.core.common.LynkCoErrorKind
import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.data.remote.gric.VehicleGateway
import dev.lynkco.probe.data.repository.VehicleSession
import dev.lynkco.probe.data.repository.LynkCoSession
import dev.lynkco.probe.data.repository.StatusSnapshot


/**
 * P3-1/3-2 手机侧 STATUS_GET 应答：检查账号、选车、ctx，回包前复核。
 * B01：缓存提交与选车校验在同一把锁里原子化（[VehicleSession.commitStatus]）；
 * 应答带内部选车代际/会话版本，发送前用 [stillValid] 再次校验（排队期间切换/退出则作废）。
 * B05：只有明确可恢复的临时故障才允许同上下文缓存回包；授权拒绝/取消/协议错误禁止回显旧数据。
 *
 * C01：一次请求从头到尾只认请求开始时抓的 [StatusSnapshot]（账号 + 选车/ctx + 会话版本 + 选车代际 + 授权代际）。
 * 授权被拒/撤权时推进授权代际 → 在途的旧请求（旧快照）不能回填缓存，直到重新授权。
 * C04：空快照（例如 HTTP 200 + data:null）不得当成功，不得写缓存。
 */
data class StatusReply(
    val json: String,
    /** C01：成功/缓存回包带请求开始时的快照；错误应答为 null（无需复核）。 */
    val snapshot: StatusSnapshot? = null,
)

class StatusResponder(
    private val session: LynkCoSession,
    private val vehicles: VehicleSession,
    private val gateway: VehicleGateway,
    private val jwt: suspend () -> LynkCoResult<String>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private fun stageOf(kind: LynkCoErrorKind): String = when (kind) {
        LynkCoErrorKind.TIMEOUT -> "timeout"
        LynkCoErrorKind.NETWORK -> "network"
        LynkCoErrorKind.ACCOUNT -> "account"
        LynkCoErrorKind.INPUT -> "input"
        LynkCoErrorKind.CANCELLED -> "account"
        LynkCoErrorKind.PROTOCOL -> "protocol"
        LynkCoErrorKind.SERVICE -> "vehicle"
        LynkCoErrorKind.UNKNOWN -> "unknown"
    }

    private fun codeOf(kind: LynkCoErrorKind): String = when (kind) {
        LynkCoErrorKind.TIMEOUT -> "TIMEOUT"
        LynkCoErrorKind.NETWORK -> "NETWORK"
        LynkCoErrorKind.ACCOUNT -> "LOGIN_REQUIRED"
        LynkCoErrorKind.CANCELLED -> "CANCELLED"
        LynkCoErrorKind.PROTOCOL -> "PROTOCOL"
        LynkCoErrorKind.SERVICE -> "VEHICLE_SERVICE"
        LynkCoErrorKind.INPUT -> "INPUT"
        LynkCoErrorKind.UNKNOWN -> "UNKNOWN"
    }

    /**
     * B05/C04：只有可恢复的临时故障才允许回显同一有效上下文的旧缓存。
     * 授权拒绝/取消/协议错/业务拒绝一律禁止；UNKNOWN 不一定是网络故障，也不再一律当临时故障。
     */
    private fun cacheAllowed(kind: LynkCoErrorKind): Boolean = when (kind) {
        LynkCoErrorKind.NETWORK, LynkCoErrorKind.TIMEOUT -> true
        else -> false
    }

    private fun err(id: String?, stage: String, code: String): StatusReply = StatusReply(StatusProtocol.error(id, stage, code))

    /** 返回要回传的 JSON 字符串；null 表示不是 STATUS 协议消息（交给原来的 PING 处理）。 */
    suspend fun handle(raw: String?): String? = handleReply(raw)?.json

    /** B01：返回带发送前复核凭据的应答。 */
    suspend fun handleReply(raw: String?): StatusReply? {
        val inbound = StatusProtocol.parseInbound(raw) ?: return null
        return when (inbound) {
            is StatusProtocol.Inbound.Bad -> err(inbound.id, "protocol", inbound.code)
            is StatusProtocol.Inbound.Get -> answer(inbound)
        }
    }

    /** C01：发送前再次校验：会话版本、账号、选车对象、选车代际、授权代际、ctx 都未变。 */
    fun stillValid(reply: StatusReply): Boolean {
        val snap = reply.snapshot ?: return true
        return session.generation() == snap.sessionVersion && vehicles.stillCurrent(snap, snap.sessionVersion)
    }

    private suspend fun answer(get: StatusProtocol.Inbound.Get): StatusReply {
        val id = get.id
        if (session.state !is LynkCoSessionState.LoggedIn) return err(id, "account", "LOGIN_REQUIRED")
        val account = session.accountId() ?: return err(id, "account", "LOGIN_REQUIRED")
        if (vehicles.account() != account) return err(id, "vehicle", "VEHICLE_REQUIRED")
        // C01：请求开始就原子地抓一份完整快照（账号 + 选车/ctx + sessionVersion + serial + authEpoch）；
        // 之后的选车/车辆都以快照里的 selection 为准，避免“先读 sel 后抓快照”之间被换车插队。
        val snap = vehicles.snapshot(session.generation())
            ?: return err(id, "vehicle", "VEHICLE_REQUIRED")
        val sel = snap.selection
        if (sel.accountId != account) return err(id, "vehicle", "VEHICLE_REQUIRED")
        if (!vehicles.acceptsCtx(get.ctx)) {
            // 不匹配：清空旧值并要求同步（下一次不带 ctx 可重新同步）
            vehicles.dropCache(account, sel.vehicleKey)
            return err(id, "ctx", "CTX_MISMATCH")
        }
        val vehicle = vehicles.vehicles().firstOrNull { it.vehicleKey == sel.vehicleKey }
            ?: return err(id, "vehicle", "VEHICLE_REQUIRED")
        val jwtResult = jwt()
        if (jwtResult is LynkCoResult.Err) {
            // C01：授权层拒绝（ACCOUNT）同样要撤权（清选车+该车缓存+推进代际），不得留下旧缓存可回显。
            if (jwtResult.error.kind == LynkCoErrorKind.ACCOUNT) vehicles.clearAfterDenial(account, sel.vehicleKey)
            // 授权未拿到：不是车辆服务错误；不拿旧缓存冒充成功。
            return err(id, stageOf(jwtResult.error.kind), codeOf(jwtResult.error.kind))
        }
        val token = (jwtResult as LynkCoResult.Ok).value
        val deviceId = session.deviceId() ?: ""
        val fetched = gateway.vehicleStatusLatest(token, vehicle, deviceId)
        // 回包前复核：账号/选车/代际/授权代际/会话版本任一变化 → 迟到结果不得返回
        if (!vehicles.stillCurrent(snap, session.generation())) return err(id, "account", "CANCELLED")
        return when (fetched) {
            is LynkCoResult.Ok -> {
                val status = VehicleStatusParser.parse(fetched.value, clock())
                // C04：空快照（没有任何可识别字段，例如 data:null）不得当成功，也不得写缓存。
                if (!status.hasSnapshot) return err(id, "vehicle", "EMPTY_SNAPSHOT")
                // C03：响应带 vin 时必须等于已选车辆；归属不符 → 不得写缓存。
                val vinInBody = VehicleStatusParser.vinOf(fetched.value)
                if (vinInBody != null && vinInBody != vehicle.vin) return err(id, "vehicle", "VEHICLE_MISMATCH")
                // B01/C01：解析（clock）期间或被拒后可能已被清空/切车/撤权；缓存提交与快照核对原子。
                if (!vehicles.commitStatus(snap, session.generation(), status)) return err(id, "vehicle", "CANCELLED")
                StatusReply(
                    json = StatusProtocol.statusResult(
                        id = id, ctx = sel.ctx, source = "cloud",
                        sampledAt = status.sampledAt, queriedAt = status.queriedAt,
                        batteryPct = status.batteryPct, rangeKm = status.rangeKm, rangeKind = status.rangeKind,
                    ),
                    snapshot = snap,
                )
            }
            is LynkCoResult.Err -> {
                // C01/C04：授权拒绝 → 清掉失效的选车与该车旧缓存、推进授权代际（在途旧请求不能回填）。
                if (fetched.error.kind == LynkCoErrorKind.ACCOUNT) vehicles.clearAfterDenial(account, sel.vehicleKey)
                val cached = if (cacheAllowed(fetched.error.kind)) vehicles.cachedStatus(account, sel.vehicleKey) else null
                if (cached != null) {
                    // 返回 cache 前再按快照复核（期间可能刚好撤权/切车）。
                    if (!vehicles.stillCurrent(snap, session.generation())) return err(id, "account", "CANCELLED")
                    StatusReply(
                        json = StatusProtocol.statusResult(
                            id = id, ctx = sel.ctx, source = "cache",
                            sampledAt = cached.sampledAt, queriedAt = cached.queriedAt,
                            batteryPct = cached.batteryPct, rangeKm = cached.rangeKm, rangeKind = cached.rangeKind,
                            reason = codeOf(fetched.error.kind),
                        ),
                        snapshot = snap,
                    )
                } else {
                    err(id, stageOf(fetched.error.kind), codeOf(fetched.error.kind))
                }
            }
        }
    }
}