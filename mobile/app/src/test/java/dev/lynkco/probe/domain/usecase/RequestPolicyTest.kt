package dev.lynkco.probe.domain.usecase

import dev.lynkco.probe.core.common.LynkCoErrorKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestPolicyTest {
    @Test fun readRetriesAtMostOnceOnAccountError() {
        assertEquals(1, RequestPolicy.accountRetryBudget(RequestNature.READ))
        assertTrue(RequestPolicy.canRetryAfterAccount(LynkCoErrorKind.ACCOUNT, RequestNature.READ))
        assertFalse(RequestPolicy.canRetryAfterAccount(LynkCoErrorKind.ACCOUNT, RequestNature.WRITE))
    }

    @Test fun writeNeverRetried() {
        assertEquals(0, RequestPolicy.accountRetryBudget(RequestNature.WRITE))
        assertFalse(RequestPolicy.canRetryAfterAccount(LynkCoErrorKind.ACCOUNT, RequestNature.WRITE))
        assertFalse(RequestPolicy.canRetryAfterAccount(LynkCoErrorKind.TIMEOUT, RequestNature.READ))
        assertFalse(RequestPolicy.canRetryAfterAccount(LynkCoErrorKind.NETWORK, RequestNature.READ))
    }

    @Test fun tokenUnavailableMeansZeroWrites() {
        assertEquals(0, RequestPolicy.writtenWhenTokenUnavailable())
    }
}
