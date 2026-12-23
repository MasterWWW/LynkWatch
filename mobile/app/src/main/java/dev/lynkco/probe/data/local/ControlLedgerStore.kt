package dev.lynkco.probe.data.local

import android.content.Context
import dev.lynkco.probe.core.security.LynkCoCrypto

/**
 * 控制账本：最小化加密保存未决订单（id/账号/车辆/版本/状态/次数，不含可重放报文与 VIN 明文）。
 * 重启后由 PhoneControlGate.importState 恢复：强制只读、待确认取消、已发未决转 UNKNOWN。
 */
class ControlLedgerStore(private val app: Context) {
    private val prefs get() = app.getSharedPreferences("lynkco-control-ledger", Context.MODE_PRIVATE)

    fun load(): String? {
        val raw = prefs.getString("ledger", null) ?: return null
        return LynkCoCrypto.decrypt(ALIAS, raw)
    }

    fun save(raw: String): Boolean = runCatching {
        prefs.edit().putString("ledger", LynkCoCrypto.encrypt(ALIAS, raw)).commit()
    }.getOrDefault(false)

    fun clear() { prefs.edit().clear().apply() }

    private companion object { const val ALIAS = "lynkco-control-ledger-key" }
}
