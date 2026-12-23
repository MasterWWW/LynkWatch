package dev.lynkco.probe.domain.repository

import dev.lynkco.probe.domain.model.AcSchedule
import dev.lynkco.probe.domain.model.ScheduleSettings
import dev.lynkco.probe.domain.model.ScheduleRunRecord

/** 计划仓库契约（第 6.8 节）。实现位于 data.repository.ScheduleRepository。 */
interface ScheduleRepositoryContract {
    val lastError: String?
    fun loadSettings(): ScheduleSettings?
    /** 任何配置修改必须递增版本；保存失败返回 false 且不产生部分状态。 */
    fun saveSettings(s: ScheduleSettings): Boolean
    fun addAc(s: ScheduleSettings, a: AcSchedule): ScheduleSettings?
    fun updateAc(s: ScheduleSettings, a: AcSchedule): ScheduleSettings?
    fun deleteAc(s: ScheduleSettings, id: String): ScheduleSettings?
    fun setEnabled(s: ScheduleSettings, id: String, enabled: Boolean): ScheduleSettings?
}

/** 执行账本契约（第 7 节）：写前原子登记，登记失败禁止请求；完成后记录结果。 */
interface ScheduleLedgerContract {
    /** 原子登记「执行中」；同 taskKey+businessDate 已存在则返回 false（禁止重复执行）。 */
    fun register(taskKey: String, businessDate: String): Boolean
    /** 更新已登记记录的结果；未登记过时返回 false。 */
    fun finish(taskKey: String, businessDate: String, status: String, message: String = ""): Boolean
    fun has(taskKey: String, businessDate: String): Boolean
    fun outcome(taskKey: String, businessDate: String): String?
    fun load(): List<ScheduleRunRecord>
    fun clearAccount(accountId: String)
}

