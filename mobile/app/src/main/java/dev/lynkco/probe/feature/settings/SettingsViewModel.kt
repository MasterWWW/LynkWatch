package dev.lynkco.probe.feature.settings

import dev.lynkco.probe.core.config.ConfigGroup
import dev.lynkco.probe.core.config.ConfigResolution
import dev.lynkco.probe.domain.model.SettingsState
import dev.lynkco.probe.domain.model.SettingsStateRules
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class SettingsUiState(
    val settings: SettingsState = SettingsState(),
    val resolutions: Map<ConfigGroup, ConfigResolution> = emptyMap(),
    val message: String = "",
    val exportText: String? = null,
)

/** 设置页 ViewModel：配置状态、标题/排序、日志导出清空、恢复默认；不直接访问网络/密钥/持久化。 */
class SettingsViewModel(
    private val loadSettings: (String?) -> SettingsState,
    private val saveSettings: (SettingsState) -> Boolean,
    private val clearSettings: (String?) -> Unit,
    private val configResolution: (ConfigGroup) -> ConfigResolution,
    private val logExport: () -> String?,
    private val logClear: () -> Boolean,
) {
    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state

    fun refresh(accountId: String?) {
        val s = loadSettings(accountId)
        _state.value = _state.value.copy(
            settings = s,
            resolutions = ConfigGroup.entries.associateWith { configResolution(it) },
        )
    }

    fun updateTitle(title: String) {
        val next = SettingsStateRules.normalize(_state.value.settings.copy(title = title))
        if (saveSettings(next)) _state.value = _state.value.copy(settings = next, message = "标题已保存")
        else _state.value = _state.value.copy(message = "标题保存失败")
    }

    fun moveCard(from: Int, to: Int) {
        val s = _state.value.settings
        if (from !in s.cardOrder.indices || to !in s.cardOrder.indices || from == to) return
        val order = s.cardOrder.toMutableList().apply { add(to, removeAt(from)) }
        val next = SettingsStateRules.normalize(s.copy(cardOrder = order))
        if (saveSettings(next)) _state.value = _state.value.copy(settings = next)
    }

    fun restoreDefaults(accountId: String?) {
        val next = SettingsStateRules.reset(_state.value.settings.copy(accountId = accountId))
        if (saveSettings(next)) _state.value = _state.value.copy(settings = next, message = "已恢复默认")
    }

    fun exportLog(): String? {
        val text = logExport()
        _state.value = _state.value.copy(exportText = text, message = if (text == null) "日志导出失败" else "日志已导出（脱敏）")
        return text
    }

    fun clearLog() {
        _state.value = _state.value.copy(exportText = null, message = if (logClear()) "日志已清空" else "日志清空失败")
    }

    fun clearOnLogout(accountId: String?) {
        clearSettings(accountId)
        _state.value = _state.value.copy(settings = SettingsState(accountId = accountId), exportText = null)
    }
}
