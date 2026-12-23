package dev.lynkco.probe.data.repository

import dev.lynkco.probe.domain.model.LynkCoVehicle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneVehicleSessionTest {
    private val vinA = "LSVAA4187N2188881"
    private val vinB = "LSVAA4187N2188882"
    private fun v(vin: String, default: Boolean = false) = LynkCoVehicle(vin, "S1", isDefault = default)

    @Test fun autoPickPrefersLastThenDefaultThenFirst() {
        val mem = HashMap<String, String>()
        val s = PhoneVehicleSession(persistVehicleKey = { a, k -> mem[a] = k; true }, loadVehicleKey = { mem[it] }, clearVehicleKey = { mem.remove(it) })
        s.setList("a", listOf(v(vinA), v(vinB, default = true)))
        val last = s.vehicles()[0].vehicleKey
        s.select(last)
        // 新会话：恢复同账号上次选择 → 选 last（即使非默认）
        val s2 = PhoneVehicleSession(persistVehicleKey = { a, k -> mem[a] = k; true }, loadVehicleKey = { mem[it] }, clearVehicleKey = { mem.remove(it) })
        s2.setList("a", listOf(v(vinA), v(vinB, default = true)))
        assertEquals(last, s2.autoPick()!!.vehicleKey)
    }

    @Test fun autoPickNullFallsBackToDefaultThenFirst() {
        val s = PhoneVehicleSession()
        s.setList("a", listOf(v(vinA), v(vinB, default = true)))
        assertEquals(s.vehicles()[1].vehicleKey, s.autoPick(null)!!.vehicleKey) // 默认优先
        s.clear()
        s.setList("a", listOf(v(vinA), v(vinB)))
        assertEquals(s.vehicles()[0].vehicleKey, s.autoPick(null)!!.vehicleKey) // 无默认 → 首辆
    }

    @Test fun emptyListRevokesSelectionAndClearsKey() {
        val mem = HashMap<String, String>()
        val s = PhoneVehicleSession(persistVehicleKey = { a, k -> mem[a] = k; true }, loadVehicleKey = { mem[it] }, clearVehicleKey = { mem.remove(it) })
        s.setList("a", listOf(v(vinA)))
        s.autoPick(null)
        assertTrue(mem.isNotEmpty())
        s.setList("a", emptyList()) // 空列表清会话选择
        assertNull(s.selectedKey())
        assertTrue(mem.isEmpty())
    }

    @Test fun staleSnapshotAfterABSwitchIsRejected() {
        val s = PhoneVehicleSession()
        s.setList("a", listOf(v(vinA), v(vinB)))
        s.select(s.vehicles()[0].vehicleKey)
        val snap = s.snapshot(1L)!!
        s.select(s.vehicles()[1].vehicleKey)
        assertFalse(s.stillCurrent(snap, 1L))
        s.select(s.vehicles()[0].vehicleKey) // B→A：仍拒绝第一次 A 的旧快照
        assertFalse(s.stillCurrent(snap, 1L))
    }

    @Test fun selectRejectsNonMemberAndPersistsOnlyOnSuccess() {
        val mem = HashMap<String, String>()
        val s = PhoneVehicleSession(persistVehicleKey = { a, k -> mem[a] = k; true }, loadVehicleKey = { mem[it] }, clearVehicleKey = { mem.remove(it) })
        s.setList("a", listOf(v(vinA)))
        assertFalse(s.select("not-a-member"))
        assertNull(s.selectedKey())
        assertTrue(s.select(s.vehicles()[0].vehicleKey))
        assertEquals(s.vehicles()[0].vehicleKey, mem["a"])
    }
}
