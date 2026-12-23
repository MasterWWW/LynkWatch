package dev.lynkco.probe.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsStateTest {
    @Test fun blankTitleRestoredToDefault() {
        assertEquals("领克助手", SettingsStateRules.normalize(SettingsState(title = "   ")).title)
        assertEquals("我的车", SettingsStateRules.normalize(SettingsState(title = " 我的车 ")).title)
    }
    @Test fun invalidCardOrderFallsBackAndResetWorks() {
        assertEquals(SettingsState.DEFAULT_CARD_ORDER, SettingsStateRules.normalize(SettingsState(cardOrder = listOf("x"))).cardOrder)
        assertEquals(SettingsState.DEFAULT_CARD_ORDER, SettingsStateRules.reset(SettingsState(title = "t")).cardOrder)
        assertEquals("领克助手", SettingsStateRules.reset(SettingsState(title = "t")).title)
    }
    @Test fun accountIsolationAndLogoutClear() {
        val s = SettingsState(accountId = "a", title = "t")
        assertTrue(SettingsStateRules.belongsTo(s, "a")); assertFalse(SettingsStateRules.belongsTo(s, "b"))
        assertEquals(null, SettingsStateRules.clearOnLogout().accountId)
    }
    @Test fun oldSettingsMissingFieldsGetDefaults() {
        val s = SettingsState()
        assertEquals(SettingsState.DEFAULT_CARD_ORDER, s.cardOrder)
        assertEquals("领克助手", s.title)
    }
}
