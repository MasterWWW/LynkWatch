package dev.lynkco.probe.worker

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import dev.lynkco.probe.domain.model.ScheduleSettings
import java.util.concurrent.TimeUnit

/** 唯一 WorkManager 任务（6.8）：每轮只排一个下一次执行点；设置变化/登录/启动时 reconcile。 */
object ScheduleScheduler {
    const val UNIQUE_NAME = "lynkco-schedule-tick"
    const val TAG = "lynkco-schedule"

    fun reconcile(context: Context, settings: ScheduleSettings?, accountId: String?, vehicleKey: String?, now: Long = System.currentTimeMillis()) {
        val wm = WorkManager.getInstance(context)
        val next = settings?.let { ScheduleNext.nextOccurrence(it, accountId, vehicleKey, now) }
        if (next == null) {
            wm.cancelUniqueWork(UNIQUE_NAME)
            return
        }
        val delay = (next.epochMs - now).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<ScheduleWork>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf("planVersion" to settings.version.toLong()))
            .addTag(TAG)
            .build()
        wm.enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_NAME)
    }
}