package dev.lynkco.probe.data.repository
import dev.lynkco.probe.domain.model.LynkCoVehicle
import dev.lynkco.probe.domain.usecase.VehicleSelectionPolicy
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/** 手机选车快照：账号 + 选车 ctx + 选车代际 + 会话代际，用于迟到回复丢弃。 */
data class PhoneVehicleSnapshot(
    val accountId: String,
    val vehicleKey: String,
    val ctx: String,
    val serial: Long,
    val sessionVersion: Long,
)

/**
 * 手机选车会话（第 6.1.1 节）：与手表 VehicleSession 分离；只持久化同账号匹配用的受保护 vehicleKey。
 * - 登录成功自动取车；恢复会话后按需刷新；空列表撤销选择并清关联缓存/预约/确认状态。
 * - 选择只接受当前列表成员；A→B→A 也拒绝旧回复（ctx/代际快照复核）。
 */
class PhoneVehicleSession(
    private val clock: () -> Long = System::currentTimeMillis,
    private val newCtx: () -> String = { "pctx-" + UUID.randomUUID().toString().take(8) },
    private val persistVehicleKey: (String, String) -> Boolean = { _, _ -> true },
    private val loadVehicleKey: (String) -> String? = { null },
    private val clearVehicleKey: (String) -> Unit = {},
) {
    private var accountId: String? = null
    private var list: List<LynkCoVehicle> = emptyList()
    private var selectedKey: String? = null
    private var ctx: String? = null
    private val serial = AtomicLong(0L)

    /** 选车/账号变化时由 runtime 接线：清理关联缓存、预约、确认状态和不匹配的手表授权上下文。 */
    @Volatile
    var changeListener: ((reason: String) -> Unit)? = null

    fun account(): String? = accountId
    fun vehicles(): List<LynkCoVehicle> = list
    fun selected(): LynkCoVehicle? = list.firstOrNull { it.vehicleKey == selectedKey }
    fun selectedKey(): String? = selectedKey
    fun context(): String? = ctx
    fun serial(): Long = serial.get()

    private fun notify(reason: String) { changeListener?.let { runCatching { it(reason) } } }

    fun onAccountChanged(id: String?) {
        if (id == accountId) return
        accountId = id
        list = emptyList(); selectedKey = null; ctx = null
        serial.incrementAndGet()
        notify("account")
    }

    /** 列表更新：空列表撤销选择并推进代际；已移除的选择被撤销。返回是否改变了当前选择。 */
    fun setList(id: String, l: List<LynkCoVehicle>): Boolean {
        onAccountChanged(id)
        val prev = selectedKey
        list = l
        var changed = false
        if (selectedKey != null && list.none { it.vehicleKey == selectedKey }) {
            selectedKey = null; ctx = null; serial.incrementAndGet(); changed = true
            clearVehicleKey(id)
        }
        if (changed) notify("vehicle")
        return prev != selectedKey
    }

    /**
     * 自动选车：上次同账号选择（加密保存）→ 首辆默认 → 首辆有效。空列表返回 null 并清选择。
     * lastVehicleKey 为 null 时按持久化的同账号 key 匹配（跨进程重启恢复）。
     */
    fun autoPick(lastVehicleKey: String? = null): LynkCoVehicle? {
        val acc = accountId ?: return null
        if (list.isEmpty()) {
            if (selectedKey != null) { selectedKey = null; ctx = null; serial.incrementAndGet(); notify("vehicle") }
            return null
        }
        val remembered = lastVehicleKey ?: loadVehicleKey(acc)
        val picked = VehicleSelectionPolicy.pick(list, remembered)?.vehicle ?: return null
        select(picked.vehicleKey)
        return picked
    }

    /** 手动切换只接受当前列表成员；切换后推进代际并持久化 vehicleKey。 */
    fun select(key: String): Boolean {
        if (list.none { it.vehicleKey == key }) return false
        if (selectedKey == key) return true
        selectedKey = key
        ctx = newCtx()
        serial.incrementAndGet()
        accountId?.let { if (!persistVehicleKey(it, key)) { /* 持久化失败不阻断内存选择，下次启动按默认规则重选 */ } }
        notify("vehicle")
        return true
    }

    /** 请求开始时的完整快照；无有效选车返回 null。 */
    fun snapshot(sessionVersion: Long): PhoneVehicleSnapshot? {
        val acc = accountId ?: return null
        val key = selectedKey ?: return null
        val c = ctx ?: return null
        return PhoneVehicleSnapshot(acc, key, c, serial.get(), sessionVersion)
    }

    /** 快照仍有效：账号、选车、ctx、代际、会话版本全都没变。 */
    fun stillCurrent(snap: PhoneVehicleSnapshot, sessionVersion: Long): Boolean =
        sessionVersion == snap.sessionVersion && accountId == snap.accountId &&
            selectedKey == snap.vehicleKey && ctx == snap.ctx && serial.get() == snap.serial

    /** 授权失效（单车撤权）：撤销选择并清关联状态。 */
    fun revokeSelection() {
        if (selectedKey != null) {
            val acc = accountId
            selectedKey = null; ctx = null; serial.incrementAndGet()
            if (acc != null) clearVehicleKey(acc)
            notify("auth")
        }
    }

    fun clear() {
        accountId = null; list = emptyList(); selectedKey = null; ctx = null
        serial.incrementAndGet()
        notify("account")
    }
}
