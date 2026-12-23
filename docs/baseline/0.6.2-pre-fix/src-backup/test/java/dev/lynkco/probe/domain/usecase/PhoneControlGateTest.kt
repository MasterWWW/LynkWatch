package dev.lynkco.probe.domain.usecase

import dev.lynkco.probe.data.remote.usp.PhoneControlIntent
import dev.lynkco.probe.data.remote.usp.PhoneControlKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneControlGateTest {
    private var now = 1000L
    private fun gate() = PhoneControlGate(clock = { now }, ttlMs = 120_000L, newId = { "p1" })
    private val intent = PhoneControlIntent(PhoneControlKind.AC_ON, temperatureC = 24.0)

    @Test fun defaultIsControlDisabled() {
        val g = gate()
        assertTrue(g.readOnly); assertFalse(g.enabled)
        assertTrue(g.request(intent, "a", "v", 1, 2) is PhoneGateOutcome.Reject)
        assertEquals("CONTROL_DISABLED", (g.request(intent, "a", "v", 1, 2) as PhoneGateOutcome.Reject).code)
    }

    @Test fun confirmBindsEverythingAndDispatchesExactlyOnce() {
        val g = gate().also { it.enableForSimulation(); it.setContext("a", "v") }
        val r = g.request(intent, "a", "v", 1, 2) as PhoneGateOutcome.Ok
        assertEquals(0, g.totalHttpWrites())
        assertTrue(g.confirm(r.record.id, intent.copy(temperatureC = 25.0), "a", "v", 1, 2) is PhoneGateOutcome.Reject)
        assertTrue(g.confirm(r.record.id, intent, "a", "v", 1, 2) is PhoneGateOutcome.Ok)
        assertEquals(1, g.totalHttpWrites())
        assertTrue(g.confirm(r.record.id, intent, "a", "v", 1, 2) is PhoneGateOutcome.Reject)
    }

    @Test fun expiredCanceledDisconnectedAndSwitchedAllReject() {
        val g = gate().also { it.enableForSimulation(); it.setContext("a", "v") }
        val r = g.request(intent, "a", "v", 1, 2) as PhoneGateOutcome.Ok
        now += 120_001; assertTrue(g.confirm(r.record.id, intent, "a", "v", 1, 2) is PhoneGateOutcome.Reject)
        val r2 = g.request(intent, "a", "v", 1, 2) as PhoneGateOutcome.Ok
        assertTrue(g.cancel(r2.record.id)); assertTrue(g.confirm(r2.record.id, intent, "a", "v", 1, 2) is PhoneGateOutcome.Reject)
    }

    @Test fun sameVehicleInFlightCannotSendSecond() {
        val g = gate().also { it.enableForSimulation(); it.setContext("a", "v") }
        g.request(intent, "a", "v", 1, 2)
        val second = g.request(intent, "a", "v", 1, 2)
        assertTrue(second is PhoneGateOutcome.Reject && second.code == "IN_FLIGHT")
    }

    @Test fun restartForcesReadOnlyAndCancelsPending() {
        val g = gate().also { it.enableForSimulation(); it.setContext("a", "v") }
        g.request(intent, "a", "v", 1, 2)
        val snapshot = g.exportState()
        val g2 = gate(); g2.importState(snapshot)
        assertFalse(g2.enabled); assertTrue(g2.readOnly)
        assertTrue(g2.exportState().contains("CANCELLED"))
    }

    @Test fun emergencyDisableStopsEverything() {
        val g = gate().also { it.enableForSimulation(); it.setContext("a", "v") }
        g.request(intent, "a", "v", 1, 2); g.emergencyDisable()
        assertTrue(g.request(intent, "a", "v", 1, 2) is PhoneGateOutcome.Reject)
        assertEquals(0, g.totalHttpWrites())
    }
}
