package dev.lynkco.probe.feature.schedule

import dev.lynkco.probe.domain.model.AcSchedule
import dev.lynkco.probe.domain.model.ScheduleRunRecord
import dev.lynkco.probe.domain.model.ScheduleSettings
import dev.lynkco.probe.domain.repository.ScheduleLedgerContract
import dev.lynkco.probe.domain.repository.ScheduleRepositoryContract
import dev.lynkco.probe.ui.ScreenState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 计划页 ViewModel：读写走领域仓库契约，改完触发唯一 WorkManager 任务重排。 */
class ScheduleViewModel(
    private val repo: ScheduleRepositoryContract,
    private val runLog: ScheduleLedgerContract? = null,
    private val accountId: () -> String?,
    private val vehicleKey: () -> String?,
    private val preview: (ScheduleSettings) -> String,
    private val onChanged: () -> Unit = {},
) {
    private val _state = MutableStateFlow<ScreenState<ScheduleSettings>>(ScreenState.Loading)
    val state: StateFlow<ScreenState<ScheduleSettings>> = _state
    var lastError: String? = null
        private set

    fun refresh() {
        val s = repo.loadSettings()
        _state.value = if (s == null) ScreenState.Error(repo.lastError ?: "计划数据损坏") else ScreenState.Content(s)
    }

    fun history(): List<ScheduleRunRecord> = runLog?.load() ?: emptyList()

    private fun content(): ScheduleSettings? = (_state.value as? ScreenState.Content<ScheduleSettings>)?.value

    private fun ensureLoaded(): ScheduleSettings? {
        content()?.let { return it }
        refresh()
        return content()
    }

    /** 保存后重新读取（版本已递增），保证 UI 与持久化版本一致。 */
    private fun apply() {
        lastError = null
        val stored = repo.loadSettings()
        if (stored == null) { lastError = repo.lastError; refresh() } else _state.value = ScreenState.Content(stored)
        onChanged()
    }

    private fun fail(msg: String? = null) { lastError = msg ?: repo.lastError ?: "保存失败" }

    fun updateSignin(enabled: Boolean, time: String, weekdaysOnly: Boolean, jitter: Int) {
        val s = ensureLoaded() ?: return
        val next = s.copy(signin = s.signin.copy(enabled = enabled, time = time, weekdaysOnly = weekdaysOnly, jitterMinutes = jitter))
        if (repo.saveSettings(next)) apply() else fail()
    }

    fun updateShare(enabled: Boolean, time: String, weekdaysOnly: Boolean, jitter: Int) {
        val s = ensureLoaded() ?: return
        val next = s.copy(share = s.share.copy(enabled = enabled, time = time, weekdaysOnly = weekdaysOnly, jitterMinutes = jitter))
        if (repo.saveSettings(next)) apply() else fail()
    }

    fun addAc(time: String): Boolean {
        val s = ensureLoaded() ?: return false
        val acc = accountId()
        if (acc == null) { fail("请先登录领克账号"); return false }
        val vk = vehicleKey()
        if (vk == null) { fail("请先在「设置 → 手机车辆」选择车辆"); return false }
        val a = AcSchedule("ac-" + java.util.UUID.randomUUID().toString().take(8), acc, vk, true, setOf(1, 2, 3, 4, 5), time)
        val next = repo.addAc(s, a)
        if (next == null) { fail(); return false }
        apply()
        return true
    }

    fun updateAc(a: AcSchedule) {
        val s = ensureLoaded() ?: return
        val next = repo.updateAc(s, a)
        if (next == null) fail() else apply()
    }

    fun toggleAc(id: String, enabled: Boolean) {
        val s = ensureLoaded() ?: return
        val next = repo.setEnabled(s, id, enabled)
        if (next == null) fail() else apply()
    }

    fun deleteAc(id: String) {
        val s = ensureLoaded() ?: return
        val next = repo.deleteAc(s, id)
        if (next == null) fail() else apply()
    }

    fun previewOf(s: ScheduleSettings): String = preview(s)
}
