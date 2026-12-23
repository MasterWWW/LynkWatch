package dev.lynkco.probe.feature.settings

import dev.lynkco.probe.domain.model.SettingsState
import dev.lynkco.probe.domain.model.SettingsStateRules

class SettingsViewModel(private val state: SettingsState) {
    fun title(): String = SettingsStateRules.normalize(state).title
    fun reset(): SettingsState = SettingsStateRules.reset(state)
    fun clearOnLogout(): SettingsState = SettingsStateRules.clearOnLogout()
}
