package com.todomd.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.todomd.Fmt
import com.todomd.Folder
import com.todomd.Pal
import com.todomd.R
import com.todomd.Store
import com.todomd.Task
import com.todomd.TaskActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

class ReminderReceiver : BroadcastReceiver() {
    companion object {
        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val appContext = context.applicationContext
        val pending = goAsync()
        receiverScope.launch {
            try {
                when (action) {
                    ReminderScheduler.ACTION_REMIND -> {
                        val id = intent.getStringExtra(ReminderScheduler.EXTRA_TASK_ID) ?: return@launch
                        handleRemind(appContext, id)
                    }
                    ReminderScheduler.ACTION_COMPLETE -> {
                        val id = intent.getStringExtra(ReminderScheduler.EXTRA_TASK_ID) ?: return@launch
                        Store.get(appContext).complete(id)
                        dismissNotification(appContext, id)
                    }
                    ReminderScheduler.ACTION_SNOOZE -> {
                        val id = intent.getStringExtra(ReminderScheduler.EXTRA_TASK_ID) ?: return@launch
                        val store = Store.get(appContext)
                        val found = store.findSuspend(id)
                        if (found != null && found.second == Folder.PLANNED) {
                            val task = found.first
                            task.remindAt = LocalDateTime.now().plusHours(1).truncatedTo(ChronoUnit.MINUTES)
                            store.saveSuspend(task, Folder.PLANNED)
                        }
                        dismissNotification(appContext, id)
                    }
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED,
                    AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> {
                        ReminderScheduler.rescheduleAll(appContext)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun handleRemind(context: Context, taskId: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val found = Store.get(context).findSuspend(taskId) ?: return
        val task = found.first
        if (found.second != Folder.PLANNED || task.completed != null) return

        ReminderScheduler.ensureChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(ReminderScheduler.notificationId(taskId), buildNotification(context, task))
    }

    private fun buildNotification(context: Context, task: Task): Notification {
        val openIntent = Intent(context, TaskActivity::class.java).apply {
            putExtra("id", task.id)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            context,
            task.id.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val completePi = actionPendingIntent(context, ReminderScheduler.ACTION_COMPLETE, task.id, 1)
        val snoozePi = actionPendingIntent(context, ReminderScheduler.ACTION_SNOOZE, task.id, 2)

        val noteLine = task.note.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
        val body = when {
            !noteLine.isNullOrEmpty() -> noteLine
            task.due != null -> "Срок: ${Fmt.dueWord(task.due!!)}"
            else -> "Напоминание о задаче"
        }

        return Notification.Builder(context, ReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setColor(Pal.ACCENT_COLOR)
            .setContentTitle(task.title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .addAction(
                Notification.Action.Builder(null, "Выполнить", completePi).build()
            )
            .addAction(
                Notification.Action.Builder(null, "Через 1 ч", snoozePi).build()
            )
            .build()
    }

    private fun actionPendingIntent(
        context: Context,
        action: String,
        taskId: String,
        salt: Int
    ): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            this.action = action
            putExtra(ReminderScheduler.EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getBroadcast(
            context,
            taskId.hashCode() * 31 + salt,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun dismissNotification(context: Context, taskId: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(ReminderScheduler.notificationId(taskId))
    }
}
