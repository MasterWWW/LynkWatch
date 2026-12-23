package dev.lynkco.probe.feature.schedule

import dev.lynkco.probe.data.repository.ScheduleRepository
import dev.lynkco.probe.domain.model.ScheduleSettings
import dev.lynkco.probe.ui.ScreenState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleViewModelTest {
    private var stored: String? = null
    private var previewCalls = 0
    private var changed = 0

    private fun vm(account: String? = "a", vehicle: String? = "v") = ScheduleViewModel(
        repo = ScheduleRepository(load = { stored }, save = { stored = it; true }),
        accountId = { account },
        vehicleKey = { vehicle },
        preview = { previewCalls++; "下一次 · 测试" },
        onChanged = { changed++ },
    )

    @Test fun refreshLoadsAndUpdatePersists() {
        val v = vm()
        v.refresh()
        val s = (v.state.value as ScreenState.Content<ScheduleSettings>).value
        assertEquals("08:30", s.signin.time)
        v.updateSignin(enabled = true, time = "09:00", weekdaysOnly = true, jitter = 10)
        val s2 = (v.state.value as ScreenState.Content<ScheduleSettings>).value
        assertTrue(s2.signin.enabled); assertEquals("09:00", s2.signin.time)
        assertTrue(s2.signin.weekdaysOnly); assertEquals(10, s2.signin.jitterMinutes)
        assertEquals(1, changed)
    }

    @Test fun addAcRequiresAccountAndVehicle() {
        assertFalse(vm(account = null).addAc("07:45"))
        assertFalse(vm(account = "a", vehicle = null).addAc("07:45"))
    }

    @Test fun fourthAcIsRejectedByRepository() {
        val v = vm()
        assertTrue(v.addAc("07:00"))
        assertTrue(v.addAc("07:15"))
        assertTrue(v.addAc("07:30"))
        assertFalse(v.addAc("07:45"))
        val s = (v.state.value as ScreenState.Content<ScheduleSettings>).value
        assertEquals(3, s.acSchedules.size)
    }
}