package com.todomd.reminder

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.todomd.Task
import com.todomd.data.AppDatabase
import java.time.ZoneId

object ReminderScheduler {
    const val CHANNEL_ID = "todomd_reminders"
    const val ACTION_REMIND = "com.todomd.ACTION_REMIND"
    const val ACTION_COMPLETE = "com.todomd.ACTION_COMPLETE"
    const val ACTION_SNOOZE = "com.todomd.ACTION_SNOOZE"
    const val EXTRA_TASK_ID = "task_id"

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(
            CHANNEL_ID,
            "Напоминания о задачах",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Уведомления о запланированных задачах"
            enableVibration(true)
        }
        nm.createNotificationChannel(ch)
    }

    fun schedule(context: Context, task: Task) {
        val remindAt = task.remindAt
        if (remindAt == null || task.completed != null) {
            cancel(context, task.id)
            return
        }
        val triggerMs = remindAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (triggerMs <= System.currentTimeMillis() - 60_000L) {
            cancel(context, task.id)
            return
        }
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = alarmPendingIntent(context, task.id)
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (canExact) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
        }
    }

    fun cancel(context: Context, taskId: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(alarmPendingIntent(context, taskId))
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(notificationId(taskId))
    }

    suspend fun rescheduleAll(context: Context) {
        val dao = AppDatabase.get(context).taskDao()
        val entities = dao.getPlannedWithReminder()
        for (entity in entities) {
            schedule(context, entity.toTask())
        }
    }

    fun notificationId(taskId: String): Int = taskId.hashCode()

    private fun alarmPendingIntent(context: Context, taskId: String): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_REMIND
            putExtra(EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getBroadcast(
            context,
            taskId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
