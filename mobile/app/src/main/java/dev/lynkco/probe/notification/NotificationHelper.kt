package dev.lynkco.probe.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** 计划提醒：仅提醒跳转前台复核，不持有 VIN、无车控发送能力。 */
object NotificationHelper {
    const val CHANNEL_ID = "schedule_reminder"
    const val TITLE = "空调预约到期"
    const val TEXT = "点击后请在应用内重新核对车辆与参数，逐项确认"

    fun buildReminderText(scheduleId: String, time: String): String = TITLE + " · " + time + " · " + scheduleId

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "计划提醒", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "签到、分享与空调预约到期提醒"
            },
        )
    }

    fun canNotify(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** 发布提醒；无通知权限或系统拒绝返回 false（页面仍保留到期记录）。 */
    fun notifyReminder(context: Context, title: String, text: String, id: Int): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        return try {
            ensureChannel(context)
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(id, n)
            true
        } catch (e: Exception) { false }
    }
}