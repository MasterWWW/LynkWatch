package dev.lynkco.probe.feature.watch

import dev.lynkco.probe.app.di.LynkCoRuntime
import dev.lynkco.probe.core.common.LynkCoError
import dev.lynkco.probe.core.common.LynkCoErrorKind
import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.data.remote.gric.GricSecrets
import dev.lynkco.probe.data.remote.gric.VehicleStatusParser
import dev.lynkco.probe.data.watch.StatusProtocol
import dev.lynkco.probe.domain.model.LynkCoVehicle
import dev.lynkco.probe.domain.model.VehicleStatus
import dev.lynkco.probe.feature.auth.lynkCoKindLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class WatchVehicleUiState(
    val message: String = "先完成领克登录；再填写 GRIC 配置并读取车辆列表。",
    val errorText: String = "",
    val list: List<LynkCoVehicle> = emptyList(),
    val status: VehicleStatus? = null,
    val source: String = "",
    val selectedCtx: String = "",
    val queryId: String = "",
    val busy: Boolean = false,
    val gricSecret: String = "",
    val lynkcoAppsecret: String = "",
    val aesKey: String = "",
    val aesIv: String = "",
)

/**
 * 手表配套车辆授权页 ViewModel：页面不再直接访问 GricApi / VehicleSession / 会话。
 * 授权失败、切车、迟到回复、空快照与缓存回显规则保持在 VM 内（C01/C03/C04/B05）。
 */
class WatchVehicleViewModel(private val runtime: LynkCoRuntime) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(
        WatchVehicleUiState(
            selectedCtx = runtime.vehicles.selection()?.ctx ?: "",
            // 同一有效会话下恢复已验证的车辆列表与缓存状态（页面重建不丢）。
            list = runtime.vehicles.vehicles(),
            status = runtime.vehicles.selection()?.let { sel -> runtime.vehicles.cachedStatus(sel.accountId, sel.vehicleKey) },
            source = if (runtime.vehicles.selection()?.let { sel -> runtime.vehicles.cachedStatus(sel.accountId, sel.vehicleKey) } != null) "cache" else "",
            gricSecret = runtime.gricSecrets?.gricSecret ?: "",
            lynkcoAppsecret = runtime.gricSecrets?.lynkcoAppsecret ?: "",
            aesKey = runtime.gricSecrets?.vehicleAesKey ?: "",
            aesIv = runtime.gricSecrets?.vehicleAesIv ?: "",
        ),
    )
    val state: StateFlow<WatchVehicleUiState> = _state

    fun close() { scope.cancel() }

    private fun update(f: (WatchVehicleUiState) -> WatchVehicleUiState) { _state.value = f(_state.value) }

    private fun fail(e: LynkCoError) {
        update {
            it.copy(errorText = e.stage + " · " + lynkCoKindLabel(e.kind) + (e.code?.let { c -> " · " + c } ?: "") + (if (e.hint.isNotBlank()) " · " + e.hint else ""))
        }
    }

    private fun clearPageState() { update { it.copy(status = null, source = "", selectedCtx = "", queryId = "") } }

    private fun onFailure(e: LynkCoError) {
        if (e.kind == LynkCoErrorKind.ACCOUNT) {
            val acc = runtime.session.accountId()
            val vk = runtime.vehicles.selection()?.vehicleKey
            if (acc != null && vk != null) runtime.vehicles.clearAfterDenial(acc, vk) else runtime.vehicles.clearSelection()
            runtime.gricApi.clearAuth(acc)
            runtime.gricJwt = null
            clearPageState()
        }
        fail(e)
    }

    fun loadVehicles() {
        val st = _state.value
        if (st.busy) return
        val account = runtime.session.accountId()
        if (account == null) { update { it.copy(message = "请先登录领克账号") }; return }
        update { it.copy(busy = true, errorText = "", message = "正在读取车辆列表…") }
        scope.launch {
            when (val t = runtime.session.tokenForRequest()) {
                is LynkCoResult.Err -> { onFailure(t.error); update { it.copy(busy = false) } }
                is LynkCoResult.Ok -> when (val auth = runtime.gricApi.ensureAuth(account, t.value, runtime.session.deviceId() ?: "")) {
                    is LynkCoResult.Err -> { onFailure(auth.error); update { it.copy(busy = false) } }
                    is LynkCoResult.Ok -> {
                        runtime.gricJwt = auth.value
                        when (val f = runtime.gricApi.favoriteVehicles(auth.value, runtime.session.deviceId() ?: "")) {
                            is LynkCoResult.Err -> { onFailure(f.error); update { it.copy(busy = false) } }
                            is LynkCoResult.Ok -> {
                                runtime.vehicles.setVehicles(account, f.value)
                                if (runtime.vehicles.selection() == null) clearPageState()
                                update {
                                    it.copy(
                                        list = f.value,
                                        busy = false,
                                        message = if (f.value.isEmpty()) "没有收藏车辆（无车）" else "车辆列表 " + f.value.size + " 辆，请选择",
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun select(v: LynkCoVehicle) {
        val st = _state.value
        if (st.busy) return
        val jwt = runtime.gricJwt ?: run { update { it.copy(message = "缺少 GRIC 授权，请先读取车辆列表") }; return }
        update { it.copy(busy = true, errorText = "") }
        scope.launch {
            when (val d = runtime.gricApi.vehicleDetail(jwt, v, runtime.session.deviceId() ?: "")) {
                is LynkCoResult.Err -> { onFailure(d.error); update { it.copy(busy = false) } }
                is LynkCoResult.Ok -> {
                    val sel = runtime.vehicles.select(v.vehicleKey)
                    if (sel == null) { update { it.copy(message = "选择失败：账号或车辆不匹配", busy = false) }; return@launch }
                    update { it.copy(selectedCtx = sel.ctx, status = null, source = "", queryId = "", message = "已选车 · " + v.displayName + " · ctx " + sel.ctx, busy = false) }
                }
            }
        }
    }

    fun refreshStatus() {
        val st = _state.value
        if (st.busy) return
        val snap = runtime.vehicles.snapshot(runtime.session.generation())
            ?: run { update { it.copy(message = "请先选车（未选车）") }; return }
        val sel = snap.selection
        val v = st.list.firstOrNull { it.vehicleKey == sel.vehicleKey }
            ?: run { update { it.copy(message = "找不到已选车辆") }; return }
        val jwt = runtime.gricJwt ?: run { update { it.copy(message = "缺少 GRIC 授权，请先读取车辆列表") }; return }
        val qid = StatusProtocol.newId()
        update { it.copy(queryId = qid, busy = true, errorText = "", message = "正在刷新车辆状态… 单 " + qid) }
        scope.launch {
            val r = runtime.gricApi.vehicleStatusLatest(jwt, v, runtime.session.deviceId() ?: "")
            if (!runtime.vehicles.stillCurrent(snap, runtime.session.generation())) {
                update { it.copy(message = "账号或车辆已变化，已丢弃迟到结果", busy = false) }
                return@launch
            }
            when (r) {
                is LynkCoResult.Err -> {
                    if (r.error.kind == LynkCoErrorKind.ACCOUNT) { onFailure(r.error); update { it.copy(busy = false) }; return@launch }
                    val cached = if (isTransientFailure(r.error.kind)) runtime.vehicles.cachedStatus(sel.accountId, sel.vehicleKey) else null
                    if (cached != null) update { it.copy(status = cached, source = "cache", message = "查询失败，显示旧值（缓存）", busy = false) }
                    else { fail(r.error); update { it.copy(busy = false) } }
                }
                is LynkCoResult.Ok -> {
                    val s = VehicleStatusParser.parse(r.value, System.currentTimeMillis())
                    if (!s.hasSnapshot) {
                        fail(LynkCoError("车辆状态", LynkCoErrorKind.PROTOCOL, "EMPTY_SNAPSHOT", "没有可用的车辆状态快照，请稍后重试"))
                        update { it.copy(busy = false) }
                        return@launch
                    }
                    val vin = VehicleStatusParser.vinOf(r.value)
                    if (vin != null && vin != v.vin) {
                        fail(LynkCoError("车辆状态", LynkCoErrorKind.PROTOCOL, "VEHICLE_MISMATCH", "返回数据不属于已选车辆"))
                        update { it.copy(busy = false) }
                        return@launch
                    }
                    if (!runtime.vehicles.commitStatus(snap, runtime.session.generation(), s)) {
                        update { it.copy(message = "账号或车辆已变化，已丢弃迟到结果", busy = false) }
                        return@launch
                    }
                    update {
                        it.copy(
                            status = s,
                            source = "cloud",
                            busy = false,
                            message = if (s.issues.isEmpty()) "已刷新（来源 cloud）" else "已刷新，但字段异常：" + s.issues.joinToString("；"),
                        )
                    }
                }
            }
        }
    }

    fun setGricSecret(v: String) = update { it.copy(gricSecret = v.trim()) }
    fun setLynkcoAppsecret(v: String) = update { it.copy(lynkcoAppsecret = v.trim()) }
    fun setAesKey(v: String) = update { it.copy(aesKey = v.trim()) }
    fun setAesIv(v: String) = update { it.copy(aesIv = v.trim()) }

    fun saveGricSecrets() {
        val st = _state.value
        runtime.saveGricSecrets(GricSecrets(gricSecret = st.gricSecret, lynkcoAppsecret = st.lynkcoAppsecret, vehicleAesKey = st.aesKey, vehicleAesIv = st.aesIv))
        update { it.copy(message = "GRIC 配置已保存到本机（加密存储，重启保留）") }
    }
}

private fun isTransientFailure(kind: LynkCoErrorKind): Boolean = when (kind) {
    LynkCoErrorKind.NETWORK, LynkCoErrorKind.TIMEOUT -> true
    else -> false
}
