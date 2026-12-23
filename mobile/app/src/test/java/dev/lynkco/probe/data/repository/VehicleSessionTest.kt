package dev.lynkco.probe.data.repository

import dev.lynkco.probe.core.common.*
import dev.lynkco.probe.core.network.*
import dev.lynkco.probe.core.security.*
import dev.lynkco.probe.domain.model.*
import dev.lynkco.probe.domain.usecase.*
import dev.lynkco.probe.data.repository.*
import dev.lynkco.probe.data.local.*
import dev.lynkco.probe.data.remote.lynkco.*
import dev.lynkco.probe.data.remote.gric.*
import dev.lynkco.probe.data.watch.*
import dev.lynkco.probe.app.di.*
import dev.lynkco.probe.feature.auth.*
import dev.lynkco.probe.feature.watch.*

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleSessionTest {
    private val car1 = LynkCoVehicle("LSVAA4187N2188881", "S1", "沪A11111", "X300", true)
    private val car2 = LynkCoVehicle("LSVAA4187N2188882", "S2", "沪A22222", "X300")
    private fun session(): VehicleSession {
        var n = 0
        return VehicleSession(clock = { 1000L }, newCtx = { "ctx-" + (++n) })
    }

    @Test fun selectRotatesCtxOnVehicleSwitchButStableWhenSameVehicle() {
        val vs = session()
        vs.setVehicles("1001", listOf(car1, car2))
        val a = vs.select(car1.vehicleKey)!!
        assertNotNull(a.ctx); assertFalse(a.ctx.contains(car1.vin)); assertFalse(a.ctx.contains(car1.vehicleKey))
        assertEquals(a.ctx, vs.select(car1.vehicleKey)!!.ctx)
        val b = vs.select(car2.vehicleKey)!!
        assertTrue(a.ctx != b.ctx)
        assertEquals(b.ctx, vs.selection()!!.ctx)
    }

    @Test fun accountChangeClearsSelectionAndCache() {
        val vs = session()
        vs.setVehicles("1001", listOf(car1))
        val sel = vs.select(car1.vehicleKey)!!
        vs.rememberStatus(sel, VehicleStatus(batteryPct = 50, queriedAt = 1))
        assertNotNull(vs.cachedStatus("1001", car1.vehicleKey))
        vs.onAccountChanged("2002")
        assertNull(vs.selection()); assertNull(vs.cachedStatus("1001", car1.vehicleKey)); assertTrue(vs.vehicles().isEmpty())
        assertNull(vs.select(car1.vehicleKey))
    }

    @Test fun cacheIsIsolatedByAccountAndVehicle() {
        val vs = session()
        vs.setVehicles("1001", listOf(car1, car2))
        val s1 = vs.select(car1.vehicleKey)!!
        vs.rememberStatus(s1, VehicleStatus(batteryPct = 50, queriedAt = 1))
        vs.rememberStatus(VehicleSelection("1002", car1.vehicleKey, "ctx-x", 1), VehicleStatus(batteryPct = 60, queriedAt = 2))
        assertEquals(50, vs.cachedStatus("1001", car1.vehicleKey)!!.batteryPct)
        assertEquals(60, vs.cachedStatus("1002", car1.vehicleKey)!!.batteryPct)
        assertNull(vs.cachedStatus("1001", car2.vehicleKey))
    }

    @Test fun ctxAcceptance() {
        val vs = session()
        vs.setVehicles("1001", listOf(car1))
        assertFalse(vs.acceptsCtx(null)) // no selection
        val sel = vs.select(car1.vehicleKey)!!
        assertTrue(vs.acceptsCtx(null)) // 首次允许无 ctx
        assertTrue(vs.acceptsCtx(sel.ctx))
        assertFalse(vs.acceptsCtx("ctx-wrong"))
    }

    @Test fun clearAllRemovesEverything() {
        val vs = session()
        vs.setVehicles("1001", listOf(car1))
        val sel = vs.select(car1.vehicleKey)!!
        vs.rememberStatus(sel, VehicleStatus(batteryPct = 50, queriedAt = 1))
        vs.clearAll()
        assertNull(vs.account()); assertNull(vs.selection()); assertTrue(vs.vehicles().isEmpty())
        assertNull(vs.cachedStatus("1001", car1.vehicleKey))
    }

    @Test fun unknownVehicleCannotBeSelected() {
        val vs = session()
        vs.setVehicles("1001", listOf(car1))
        assertNull(vs.select("nosuch"))
    }
}
