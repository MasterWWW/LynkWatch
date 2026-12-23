package dev.lynkco.probe.domain.model

/** 个性化设置：标题自定义、卡片排序、恢复默认。跨账号隔离；退出清理。 */
data class SettingsState(
    val accountId: String? = null,
    val title: String = "领克助手",
    val cardOrder: List<String> = DEFAULT_CARD_ORDER,
    val version: Int = 1,
) {
    companion object {
        val DEFAULT_CARD_ORDER = listOf("today", "control", "trip", "schedule")
    }
}

object SettingsStateRules {
    fun normalize(s: SettingsState): SettingsState {
        val title = s.title.trim().ifEmpty { "领克助手" }.take(20)
        val order = if (s.cardOrder.toSet() == SettingsState.DEFAULT_CARD_ORDER.toSet() && s.cardOrder.size == 4) s.cardOrder else SettingsState.DEFAULT_CARD_ORDER
        return s.copy(title = title, cardOrder = order)
    }

    fun reset(s: SettingsState): SettingsState = s.copy(title = "领克助手", cardOrder = SettingsState.DEFAULT_CARD_ORDER)
    fun belongsTo(s: SettingsState, accountId: String?): Boolean = s.accountId == accountId
    fun clearOnLogout(): SettingsState = SettingsState(accountId = null)
}
