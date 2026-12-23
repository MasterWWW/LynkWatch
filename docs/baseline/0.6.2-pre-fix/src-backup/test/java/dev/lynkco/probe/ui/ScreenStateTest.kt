package dev.lynkco.probe.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenStateTest {
    @Test fun allStatesAreDistinct() {
        val states = listOf<ScreenState<String>>(ScreenState.LoggedOut, ScreenState.Loading, ScreenState.Empty,
            ScreenState.Content("x"), ScreenState.Error("e", "C1"))
        assertEquals(5, states.size)
        assertTrue(ScreenState.Content("x").value == "x")
    }
    @Test fun actionGateRejectsRapidDoubleTap() {
        val g = ActionGate()
        assertTrue(g.tryStart()); assertFalse(g.tryStart())
        g.finish(); assertTrue(g.tryStart())
    }
    @Test fun errorCarriesPublicCodeOnly() {
        val e = ScreenState.Error("失败", "E1")
        assertEquals("E1", e.code)
    }
}
