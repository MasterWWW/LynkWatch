package dev.lynkco.probe.data.repository

import dev.lynkco.probe.domain.model.AcSchedule
import dev.lynkco.probe.domain.model.ScheduleSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleRepositoryTest {
    private var text: String? = null
    private var fail = false
    private fun repo() = ScheduleRepository({ text }, { t -> if (fail) false else run { text = t; true } })
    private fun ac(i: String) = AcSchedule(i, "a", "v", true, setOf(1, 2, 3, 4, 5), "07:45", 24.0, 1, 1)

    @Test fun addUpToThreeAndRejectFourth() {
        val r = repo(); var s: ScheduleSettings = ScheduleSettings()
        for (i in 1..3) s = r.addAc(s, ac("s" + i))!!
        assertEquals(3, s.acSchedules.size)
        assertNull(r.addAc(s, ac("s4"))); assertEquals("最多 3 条空调预约", r.lastError)
    }
    @Test fun editDeleteDisableRoundtrip() {
        val r = repo(); var s = r.addAc(ScheduleSettings(), ac("s1"))!!
        s = r.updateAc(s, s.acSchedules[0].copy(temperatureC = 26.5, seatHeatLevel = 3, wheelHeatLevel = 2))!!
        s = r.setEnabled(s, "s1", false)!!
        val loaded = repo().loadSettings()!!
        assertEquals(26.5, loaded.acSchedules[0].temperatureC, 0.0)
        assertEquals(3, loaded.acSchedules[0].seatHeatLevel); assertFalse(loaded.acSchedules[0].enabled)
        assertEquals(2, loaded.acSchedules[0].wheelHeatLevel)
        s = r.deleteAc(s, "s1")!!; assertTrue(s.acSchedules.isEmpty())
    }
    @Test fun corruptJsonIsReportedAndNotReset() {
        text = "{bad"
        val r = repo(); assertNull(r.loadSettings()); assertNotNull(r.lastError)
    }
    @Test fun writeFailureIsVisibleAndKeepsOldValue() {
        val r = repo(); val s = r.addAc(ScheduleSettings(), ac("s1"))!!
        fail = true; assertNull(r.addAc(s, ac("s2"))); assertNotNull(r.lastError)
        assertTrue(repo().loadSettings()!!.acSchedules.size == 1)
    }
    @Test fun invalidTimeOrTempDoesNotCrash() {
        val s = ScheduleSettings(acSchedules = listOf(ac("s1").copy(time = "bad", temperatureC = 100.0)))
        assertTrue(repo().saveSettings(s))
    }

    @Test fun everySaveIncrementsPlanVersion() {
        val r = repo()
        val v0 = r.loadSettings()!!.version
        r.saveSettings(ScheduleSettings(signin = dev.lynkco.probe.domain.model.DailyTaskSetting(true)))
        val v1 = repo().loadSettings()!!.version
        assertTrue(v1 > v0)
        r.saveSettings(repo().loadSettings()!!)
        assertTrue(repo().loadSettings()!!.version > v1)
    }
}
