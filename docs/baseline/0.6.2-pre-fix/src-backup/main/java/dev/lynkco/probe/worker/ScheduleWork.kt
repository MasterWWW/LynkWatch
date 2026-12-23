package dev.lynkco.probe.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.lynkco.probe.app.di.LynkCoRuntime
import dev.lynkco.probe.data.repository.LynkCoSessionState
import dev.lynkco.probe.domain.usecase.CheckinFlow
import dev.lynkco.probe.domain.usecase.ShareFlow
import dev.lynkco.probe.notification.NotificationHelper
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** WorkManager 入口：读最新开关/账号/计划/时间，执行到期动作后重排下一轮。无车控写能力。 */
class ScheduleWork(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val runtime = LynkCoRuntime.shared(applicationContext)
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val zdt = Instant.ofEpochMilli(now).atZone(zone)
        val today = LocalDate.now(zone)
        val nowMinute = zdt.hour * 60 + zdt.minute

        val ledger = WorkerLedger()
        runtime.scheduleRunLog.load().forEach { r ->
            if (r.taskKey.isNotBlank()) { ledger.markProcessed(r.taskKey, r.status); ledger.recordVersion(r.taskKey, 0L) }
        }

        val executor = ScheduleExecutor(
            loadSettings = { runtime.scheduleRepository.loadSettings() },
            restoreSession = { runtime.session.restore() is LynkCoSessionState.LoggedIn },
            accountId = { runtime.session.accountId() },
            deviceId = { runtime.session.deviceId() },
            vehicleKey = { runtime.phoneVehicles.selectedKey() ?: runtime.vehicles.selection()?.vehicleKey },
            businessDate = { today.toString() },
            nowMinutes = { nowMinute },
            nowEpochMs = { System.currentTimeMillis() },
            ledger = ledger,
            tokenForRequest = { runtime.session.tokenForRequest() },
            runSignin = { dev, tok ->
                val out = CheckinFlow(runtime.taskApi).run(dev, tok)
                when { out.already -> "已签到"; out.ok -> "签到完成"; else -> "签到失败:" + out.message }
            },
            runShare = { dev, tok ->
                val out = ShareFlow.run(runtime.taskApi, dev, tok)
                out.state.name + if (out.message.isBlank()) "" else ":" + out.message
            },
            notifyAc = { id, time ->
                NotificationHelper.notifyReminder(applicationContext, NotificationHelper.TITLE, NotificationHelper.buildReminderText(id, time), (id + time).hashCode())
            },
            record = { runtime.scheduleRunLog.mark(it) },
            reschedule = { runtime.reconcileSchedule(applicationContext) },
        )
        executor.execute()
        return Result.success()
    }
}