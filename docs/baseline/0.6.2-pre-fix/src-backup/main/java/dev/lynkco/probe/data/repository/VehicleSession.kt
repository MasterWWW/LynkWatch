package dev.lynkco.probe.data.repository
import dev.lynkco.probe.domain.model.VehicleStatus
import dev.lynkco.probe.domain.model.LynkCoVehicle


import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/** 选车结果。ctx 为随机不透明串，不含 VIN（P3-1）。 */
data class VehicleSelection(val accountId: String, val vehicleKey: String, val ctx: String, val selectedAt: Long)

/**
 * C01：一次状态请求开始时的完整快照 —— 账号 + 选车（车辆/ctx）+ 会话版本 + 选车代际 + 授权代际。
 * 提交缓存与发送前复核都只认这一份快照；任何失效操作都会推进其中某个版本，旧快照随之失效。
 */
data class StatusSnapshot(
    val accountId: String,
    val selection: VehicleSelection,
    val sessionVersion: Long,
    val serial: Long,
    val authEpoch: Long,
)

/**
 * P2-3 选车与缓存：缓存按「账号 + 车辆」隔离；退出或换号清空；切车轮换 ctx。
 * 只保存内存，不写盘。
 *
 * C01：新增授权代际 [authEpoch] —— 授权被拒/撤权时推进；在途的旧请求拿旧快照无法回填缓存。
 * C05：失效事件（换号 / 切车 / 授权撤销）通过 [invalidateListener] 通知（LynkCoRuntime 接上表端主动失效）。
 */
class VehicleSession(
    private val clock: () -> Long = System::currentTimeMillis,
    private val newCtx: () -> String = { "ctx-" + UUID.randomUUID().toString().replace("-", "").take(12) },
) {
    private var accountId: String? = null
    private var allVehicles: List<LynkCoVehicle> = emptyList()
    private var selected: VehicleSelection? = null
    private val cache = mutableMapOf<String, VehicleStatus>()
    /** B01：选车/账号/列表/缓存代际。任何会让排队应答、旧缓存失效的变化都会推进它。 */
    private val selectionSerial = AtomicLong(0L)
    /** C01：授权代际。授权被拒/撤权时推进；旧快照因此无法回填缓存，直到重新授权。 */
    private val authEpoch = AtomicLong(0L)

    /** C05：失效通知（"account" / "vehicle" / "auth"）。仅 LynkCoRuntime 设置，测试默认不设。 */
    @Volatile
    var invalidateListener: ((String) -> Unit)? = null

    /** B01：发送前复核用的「选车代际」。 */
    fun selectionSerial(): Long = selectionSerial.get()

    /** C01：授权代际（快照比对用）。 */
    fun authEpoch(): Long = authEpoch.get()

    private fun notifyInvalidated(reason: String) {
        val l = invalidateListener ?: return
        runCatching { l(reason) }
    }

    @Synchronized
    fun onAccountChanged(id: String?) {
        if (id == accountId) return
        accountId = id
        allVehicles = emptyList()
        selected = null
        cache.clear()
        selectionSerial.incrementAndGet()
        authEpoch.incrementAndGet()
        notifyInvalidated("account")
    }

    @Synchronized
    fun setVehicles(id: String, list: List<LynkCoVehicle>) {
        onAccountChanged(id)
        val changed = allVehicles != list
        allVehicles = list
        // B05：列表更新后必须撤销「已被移除车辆」的选择并清掉其旧缓存。
        val keys = list.map { it.vehicleKey }.toSet()
        val cur = selected
        val revoked = cur != null && cur.vehicleKey !in keys
        if (revoked) selected = null
        val it = cache.entries.iterator()
        while (it.hasNext()) {
            val vk = it.next().key.substringAfter('|')
            if (vk !in keys) it.remove()
        }
        // PEER-S2-6：列表没变且未撤选时不推进代际（避免把在途查询当成换车而保守 CANCELLED）。
        if (changed || revoked) selectionSerial.incrementAndGet()
        if (revoked) notifyInvalidated("vehicle")
    }

    @Synchronized fun vehicles(): List<LynkCoVehicle> = allVehicles

    @Synchronized fun account(): String? = accountId

    @Synchronized fun selection(): VehicleSelection? = selected

    /** 选择车辆：同一账号同一车重复选返回同一 ctx；换车/换号生成新 ctx。 */
    @Synchronized
    fun select(vehicleKey: String): VehicleSelection? {
        val acc = accountId ?: return null
        if (allVehicles.none { it.vehicleKey == vehicleKey }) return null
        val old = selected
        if (old != null && old.accountId == acc && old.vehicleKey == vehicleKey) return old
        val next = VehicleSelection(acc, vehicleKey, newCtx(), clock())
        selected = next
        selectionSerial.incrementAndGet()
        notifyInvalidated("vehicle")
        return next
    }

    @Synchronized
    fun clearSelection() {
        if (selected != null) { selected = null; selectionSerial.incrementAndGet(); notifyInvalidated("vehicle") }
    }

    /** 退出/换号时由 LynkCoSession.onAccountStateCleared 调用。 */
    @Synchronized
    fun clearAll() {
        accountId = null
        allVehicles = emptyList()
        selected = null
        cache.clear()
        selectionSerial.incrementAndGet()
        authEpoch.incrementAndGet()
        notifyInvalidated("account")
    }

    /**
     * C01：请求开始时抓一份完整快照。没有有效选车返回 null（调用方按 VEHICLE_REQUIRED 处理）。
     */
    @Synchronized
    fun snapshot(sessionVersion: Long): StatusSnapshot? {
        val cur = selected ?: return null
        val acc = accountId ?: return null
        if (cur.accountId != acc) return null
        return StatusSnapshot(acc, cur, sessionVersion, selectionSerial.get(), authEpoch.get())
    }

    /** C01：快照是否仍有效（会话版本、账号、选车对象、选车代际、授权代际全都没变）。 */
    @Synchronized
    fun stillCurrent(snap: StatusSnapshot, sessionVersion: Long): Boolean =
        sessionVersion == snap.sessionVersion &&
            accountId == snap.accountId &&
            selected == snap.selection &&
            selectionSerial.get() == snap.serial &&
            authEpoch.get() == snap.authEpoch

    /**
     * C01：缓存提交必须带请求开始时的快照；在这一把锁里逐项核对后才写，绝不无条件写。
     * 审核失败（含并发撤权把 authEpoch 推进）→ 返回 false，旧请求不得回填。
     */
    @Synchronized
    fun commitStatus(snap: StatusSnapshot, sessionVersion: Long, status: VehicleStatus): Boolean {
        if (sessionVersion != snap.sessionVersion) return false
        if (accountId != snap.accountId || selected != snap.selection) return false
        if (selectionSerial.get() != snap.serial || authEpoch.get() != snap.authEpoch) return false
        cache[key(snap.accountId, snap.selection.vehicleKey)] = status
        return true
    }

    /**
     * 仅供测试预置缓存（绕过快照）。生产路径（StatusResponder / VehicleScreen）禁止调用，
     * 一律走 [commitStatus]（C01：已移除无条件写缓存路径）。
     */
    @Synchronized
    fun rememberStatus(sel: VehicleSelection, status: VehicleStatus) {
        cache[key(sel.accountId, sel.vehicleKey)] = status
    }

    @Synchronized
    fun cachedStatus(account: String, vehicleKey: String): VehicleStatus? = cache[key(account, vehicleKey)]

    /** C01：授权被拒/撤权 → 清该车缓存 + 推进授权代际（在途旧请求因此不能回填，直到重新授权）。 */
    @Synchronized
    fun revokeAuthorization(account: String, vehicleKey: String) {
        cache.remove(key(account, vehicleKey))
        authEpoch.incrementAndGet()
        selectionSerial.incrementAndGet()
        notifyInvalidated("auth")
    }

    /** ctx 不匹配时清旧值。同样推进代际，使在途的旧请求失效。 */
    @Synchronized
    fun dropCache(account: String, vehicleKey: String) {
        cache.remove(key(account, vehicleKey))
        authEpoch.incrementAndGet()
        selectionSerial.incrementAndGet()
        notifyInvalidated("vehicle")
    }

    @Synchronized
    fun dropAllCache() { cache.clear(); authEpoch.incrementAndGet(); selectionSerial.incrementAndGet() }

    /** C04：授权被拒后清掉「失效的选车 + 对应缓存」；页面旧状态随后由页面自己清空。 */
    @Synchronized
    fun clearAfterDenial(account: String, vehicleKey: String) {
        cache.remove(key(account, vehicleKey))
        if (selected?.accountId == account && selected?.vehicleKey == vehicleKey) selected = null
        authEpoch.incrementAndGet()
        selectionSerial.incrementAndGet()
        notifyInvalidated("auth")
    }

    /** 首次查询允许不带 ctx；带了 ctx 就必须等于当前选车的 ctx（不匹配只能清空旧值并要求同步）。 */
    @Synchronized
    fun acceptsCtx(ctx: String?): Boolean {
        val s = selected ?: return false
        return ctx == null || ctx == s.ctx
    }

    private fun key(account: String, vehicleKey: String) = account + "|" + vehicleKey
}
