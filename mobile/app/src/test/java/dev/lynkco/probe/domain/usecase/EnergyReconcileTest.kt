package dev.lynkco.probe.domain.usecase

import dev.lynkco.probe.domain.model.EnergyReconcile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnergyReconcileTest {
    @Test fun zeroBeforePositiveDiffIsConfirmed() {
        val r = EnergyReconcile.reconcile(0, 2, 2)
        assertEquals(2, r.diff); assertTrue(r.confirmedIncrease); assertEquals(2, r.rewardFromApi)
    }
    @Test fun negativeAndEqualDoNotShowReward() {
        assertFalse(EnergyReconcile.reconcile(10, 8).confirmedIncrease)
        assertFalse(EnergyReconcile.reconcile(10, 10).confirmedIncrease)
    }
    @Test fun missingOneSideIsUnknown() {
        assertNull(EnergyReconcile.reconcile(null, 10).diff)
        assertNull(EnergyReconcile.reconcile(10, null).diff)
        assertEquals("积分读取失败，差值未知", EnergyReconcile.reconcile(10, null).note)
    }
    @Test fun apiRewardAndObservedDiffAreIndependent() {
        val r = EnergyReconcile.reconcile(10, 12, null)
        assertNull(r.rewardFromApi); assertEquals(2, r.diff); assertTrue(r.confirmedIncrease)
    }
}
