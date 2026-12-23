package dev.lynkco.probe.domain.usecase

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlReceiptTest {
    @Test fun acceptanceIdPrefersSessionIdThenRequestId() {
        assertEquals("s1", ControlReceipt.acceptanceId(JSONObject("{\"sessionId\":\"s1\",\"requestId\":\"r1\"}")))
        assertEquals("r1", ControlReceipt.acceptanceId(JSONObject("{\"requestId\":\"r1\"}")))
        assertNull(ControlReceipt.acceptanceId(JSONObject("{}")))
        assertNull(ControlReceipt.acceptanceId(null))
    }

    @Test fun pendingToSuccessAndFailure() {
        assertEquals(ReceiptPhase.PENDING, ControlReceipt.interpret(null).phase)
        assertEquals(ReceiptPhase.PENDING, ControlReceipt.interpret("3").phase)
        val ok = ControlReceipt.interpret("1"); assertEquals(ReceiptPhase.SUCCESS, ok.phase); assertTrue(ok.terminal)
        assertEquals(ReceiptPhase.FAILED, ControlReceipt.interpret("2").phase)
        assertEquals(ReceiptPhase.REJECTED_IN_USE, ControlReceipt.interpret("2", "2422").phase)
        assertEquals(ReceiptPhase.UNKNOWN, ControlReceipt.interpret("9").phase)
        assertEquals(ReceiptPhase.SUCCESS, ControlReceipt.interpret(1).phase)
    }

    @Test fun maxTwentyPolls() {
        assertTrue(ControlReceipt.shouldContinue(19)); assertFalse(ControlReceipt.shouldContinue(20))
        assertEquals(4000L, ControlReceipt.POLL_INTERVAL_MS); assertEquals(20, ControlReceipt.MAX_POLLS)
    }
}
