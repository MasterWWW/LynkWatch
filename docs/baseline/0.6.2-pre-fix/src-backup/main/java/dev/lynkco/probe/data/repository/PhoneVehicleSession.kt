package dev.lynkco.probe.data.repository
import dev.lynkco.probe.domain.usecase.VehicleSelectionPolicy
import dev.lynkco.probe.domain.model.LynkCoVehicle


/** 手机选车会话：与手表 VehicleSession 分离；只持久化同账号匹配用的受保护 vehicleKey。 */
class PhoneVehicleSession(private val newCtx: () -> String = { "pctx-" + java.util.UUID.randomUUID().toString().take(8) }) {
    private var accountId: String? = null
    private var list: List<LynkCoVehicle> = emptyList()
    private var selectedKey: String? = null
    private var ctx: String? = null
    private var lastPromptKey: String? = null

    fun account(): String? = accountId
    fun vehicles(): List<LynkCoVehicle> = list
    fun selected(): LynkCoVehicle? = list.firstOrNull { it.vehicleKey == selectedKey }
    fun selectedKey(): String? = selectedKey
    fun context(): String? = ctx

    fun onAccountChanged(id: String?) {
        if (id != accountId) { accountId = id; list = emptyList(); selectedKey = null; ctx = null }
    }

    /** 列表更新：已移除的选择被撤销。返回是否改变了当前选择。 */
    fun setList(id: String, l: List<LynkCoVehicle>) {
        onAccountChanged(id)
        val prev = selectedKey
        list = l
        if (selectedKey != null && list.none { it.vehicleKey == selectedKey }) { selectedKey = null; ctx = null }
        return Unit
    }

    /** 自动选车：上次选择（存于同账号的 lastKey）→ 默认 → 首辆。 */
    fun autoPick(lastVehicleKey: String?): LynkCoVehicle? {
        val p = VehicleSelectionPolicy.pick(list, lastVehicleKey)?.vehicle ?: return null
        select(p.vehicleKey)
        return p
    }

    fun select(key: String): Boolean {
        if (list.none { it.vehicleKey == key }) return false
        if (selectedKey == key) return true
        selectedKey = key
        ctx = newCtx()
        return true
    }

    fun clear() { accountId = null; list = emptyList(); selectedKey = null; ctx = null }
}
