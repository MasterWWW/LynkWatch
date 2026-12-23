package dev.lynkco.probe.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlDispatchTest {
    @Test fun onlyExplicitBusyGetsOneRetryAfterSixSeconds() {
        val d = ControlDispatchPolicy.decide(DispatchFailureKind.BUSY_NOT_ACCEPTED, 1, true, true)
        assertTrue(d.allowRetry); assertEquals(6000L, d.delayMs)
        assertFalse(ControlDispatchPolicy.decide(DispatchFailureKind.BUSY_NOT_ACCEPTED, 2, true, true).allowRetry)
    }
    @Test fun contextOrConfirmInvalidStopsRetry() {
        assertFalse(ControlDispatchPolicy.decide(DispatchFailureKind.BUSY_NOT_ACCEPTED, 1, false, true).allowRetry)
        assertFalse(ControlDispatchPolicy.decide(DispatchFailureKind.BUSY_NOT_ACCEPTED, 1, true, false).allowRetry)
        assertFalse(ControlDispatchPolicy.decide(DispatchFailureKind.BUSY_NOT_ACCEPTED, 1, true, true, enabled = false).allowRetry)
    }
    @Test fun allOtherFailuresNeverRetry() {
        for (k in listOf(DispatchFailureKind.ACCOUNT, DispatchFailureKind.TIMEOUT, DispatchFailureKind.SECURITY_VERIFICATION,
            DispatchFailureKind.ACCEPTED, DispatchFailureKind.MISSING_ID, DispatchFailureKind.OTHER)) {
            assertFalse(ControlDispatchPolicy.decide(k, 1, true, true).allowRetry)
        }
    }
}
