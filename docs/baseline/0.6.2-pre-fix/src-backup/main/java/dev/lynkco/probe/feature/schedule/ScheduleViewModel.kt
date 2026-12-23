package dev.lynkco.probe.feature.schedule

import dev.lynkco.probe.data.repository.ScheduleRepository
import dev.lynkco.probe.domain.model.AcSchedule
import dev.lynkco.probe.domain.model.ScheduleSettings
import dev.lynkco.probe.ui.ScreenState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 计划页 ViewModel：读写走 ScheduleRepository，改完触发唯一 WorkManager 任务重排。 */
class ScheduleViewModel(
    private val repo: ScheduleRepository,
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

    private fun content(): ScheduleSettings? = (_state.value as? ScreenState.Content<ScheduleSettings>)?.value

    /** 未加载/加载失败时先尝试读取一次，避免静默失败。 */
    private fun ensureLoaded(): ScheduleSettings? {
        content()?.let { return it }
        refresh()
        return content()
    }

    private fun apply(next: ScheduleSettings) {
        lastError = null
        _state.value = ScreenState.Content(next)
        onChanged()
    }

    private fun fail(msg: String? = null) { lastError = msg ?: repo.lastError ?: "保存失败" }

    fun updateSignin(enabled: Boolean, time: String, weekdaysOnly: Boolean, jitter: Int) {
        val s = ensureLoaded() ?: return
        val next = s.copy(signin = s.signin.copy(enabled = enabled, time = time, weekdaysOnly = weekdaysOnly, jitterMinutes = jitter))
        if (repo.saveSettings(next)) apply(next) else fail()
    }

    fun updateShare(enabled: Boolean, time: String, weekdaysOnly: Boolean, jitter: Int) {
        val s = ensureLoaded() ?: return
        val next = s.copy(share = s.share.copy(enabled = enabled, time = time, weekdaysOnly = weekdaysOnly, jitterMinutes = jitter))
        if (repo.saveSettings(next)) apply(next) else fail()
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
        apply(next)
        return true
    }

    fun toggleAc(id: String, enabled: Boolean) {
        val s = ensureLoaded() ?: return
        val next = repo.setEnabled(s, id, enabled)
        if (next == null) fail() else apply(next)
    }

    fun deleteAc(id: String) {
        val s = ensureLoaded() ?: return
        val next = repo.deleteAc(s, id)
        if (next == null) fail() else apply(next)
    }

    fun previewOf(s: ScheduleSettings): String = preview(s)
}