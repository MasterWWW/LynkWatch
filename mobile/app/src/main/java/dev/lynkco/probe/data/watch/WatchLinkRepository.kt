package dev.lynkco.probe.data.watch

import android.content.Context
import dev.lynkco.probe.core.security.KeyStoreBox

/** 手表互联页的存储与 SDK 适配：页面/ViewModel 不直接碰 KeyStoreBox 与 Bridge。 */
class WatchLinkRepository(private val app: Context) {
    fun savedKey(): String? = KeyStoreBox.load(app)

    fun connect(key: String) { Bridge.connect(app, key) }

    fun clearSaved(): Boolean {
        val ok = runCatching { KeyStoreBox.clear(app) }.isSuccess
        if (ok && Bridge.ready) Bridge.state = "已清除本机配置 · 重启应用后重新鉴权"
        return ok
    }

    fun state(): String = Bridge.state
    fun incoming(): String = Bridge.incoming
    fun outgoing(): String = Bridge.outgoing
    fun ready(): Boolean = Bridge.ready
    fun busy(): Boolean = Bridge.busy
}