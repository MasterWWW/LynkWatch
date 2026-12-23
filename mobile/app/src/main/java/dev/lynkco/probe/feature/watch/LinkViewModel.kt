package dev.lynkco.probe.feature.watch

import dev.lynkco.probe.data.watch.WatchLinkRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 互联页 ViewModel：持有输入与已保存密钥状态；SDK/存储经 WatchLinkRepository。 */
class LinkViewModel(private val repo: WatchLinkRepository) {
    private val _key = MutableStateFlow("")
    private val _saved = MutableStateFlow<String?>(repo.savedKey())
    val key: StateFlow<String> = _key
    val saved: StateFlow<String?> = _saved

    fun setKey(v: String) { _key.value = v.trim() }

    fun connect() {
        val k = _saved.value ?: _key.value
        if (k.isNotBlank()) { repo.connect(k); _key.value = "" }
    }

    fun clearSaved() {
        if (repo.clearSaved()) _saved.value = null
    }

    fun canConnect(): Boolean = _saved.value != null || _key.value.isNotBlank()
    fun canClear(): Boolean = !repo.busy() && (_saved.value != null || repo.ready())

    // Bridge 为 Compose 状态，经仓库透传后页面仍会随内部状态重组。
    fun state() = repo.state()
    fun incoming() = repo.incoming()
    fun outgoing() = repo.outgoing()
    fun ready() = repo.ready()
    fun busy() = repo.busy()
}