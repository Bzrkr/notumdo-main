package com.todomd

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Виджет: список «Запланировано» / «Завершено» (переключается кнопкой ⇅),
 * обновить, добавить, открыть приложение. Режим хранится отдельно для каждого виджета.
 */
class TodoWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) manager.updateAppWidget(id, build(context, id))
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        val e = prefs(context).edit()
        for (id in ids) e.remove("done_$id")
        e.apply()
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_REFRESH -> refresh(context)
            ACTION_SWITCH -> {
                val id = intent.getIntExtra(
                    AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
                )
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    val m = AppWidgetManager.getInstance(context)
                    prefs(context).edit().putBoolean("done_$id", !isDone(context, id)).apply()
                    m.updateAppWidget(id, build(context, id))
                    m.notifyAppWidgetViewDataChanged(id, R.id.widget_list)
                }
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.todomd.REFRESH"
        const val ACTION_SWITCH = "com.todomd.SWITCH"
        private const val COMPLETE_VISUAL_DELAY_MS = 800L

        private val pendingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val pendingTokens = ConcurrentHashMap<String, Long>()

        fun isPending(id: String): Boolean = pendingTokens.containsKey(id)

        fun toggleStar(context: Context, id: String) {
            val app = context.applicationContext
            pendingScope.launch {
                Store.get(app).toggleStar(id)
            }
        }

        fun toggleComplete(context: Context, id: String, isDone: Boolean) {
            val app = context.applicationContext
            if (pendingTokens.remove(id) != null) {
                refresh(app)
                return
            }
            val token = System.nanoTime()
            pendingTokens[id] = token
            refresh(app)
            pendingScope.launch {
                delay(COMPLETE_VISUAL_DELAY_MS)
                if (pendingTokens.remove(id, token)) {
                    val store = Store.get(app)
                    val res = if (isDone) store.restore(id) else store.complete(id)
                    if (res == null) refresh(app)
                }
            }
        }

        private fun prefs(ctx: Context) = ctx.getSharedPreferences("widget", Context.MODE_PRIVATE)

        /** true — виджет показывает завершённые задачи. */
        fun isDone(ctx: Context, widgetId: Int): Boolean = prefs(ctx).getBoolean("done_$widgetId", false)

        /** Перечитать файлы и перерисовать список во всех виджетах. */
        fun refresh(context: Context) {
            val m = AppWidgetManager.getInstance(context)
            val ids = m.getAppWidgetIds(ComponentName(context, TodoWidget::class.java))
            if (ids.isNotEmpty()) m.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
        }

        private fun build(ctx: Context, id: Int): RemoteViews {
            val rv = RemoteViews(ctx.packageName, R.layout.widget)
            val done = isDone(ctx, id)

            rv.setTextViewText(R.id.w_title, if (done) "Завершено" else "Запланировано")
            rv.setTextViewText(
                R.id.widget_empty,
                if (done) "Нет завершённых задач" else "Нет запланированных задач"
            )

            val svc = Intent(ctx, WidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                data = Uri.parse("todo://widget/$id")
            }
            rv.setRemoteAdapter(R.id.widget_list, svc)
            rv.setEmptyView(R.id.widget_list, R.id.widget_empty)

            // нажатия по строкам: завершить / вернуть / звезда / открыть (см. WidgetActionActivity)
            val template = PendingIntent.getActivity(
                ctx, 0,
                Intent(ctx, WidgetActionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            rv.setPendingIntentTemplate(R.id.widget_list, template)

            val imm = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

            val openApp = PendingIntent.getActivity(
                ctx, 1,
                Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                imm
            )
            rv.setOnClickPendingIntent(R.id.w_title, openApp)
            rv.setOnClickPendingIntent(R.id.w_more, openApp)

            val add = PendingIntent.getActivity(
                ctx, 2,
                Intent(ctx, TaskActivity::class.java)
                    .putExtra("today", true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                imm
            )
            rv.setOnClickPendingIntent(R.id.w_add, add)

            val refresh = PendingIntent.getBroadcast(
                ctx, 3,
                Intent(ctx, TodoWidget::class.java).setAction(ACTION_REFRESH),
                imm
            )
            rv.setOnClickPendingIntent(R.id.w_refresh, refresh)

            // ⇅ переключатель; requestCode уникален для каждого виджета
            val switch = PendingIntent.getBroadcast(
                ctx, 1000 + id,
                Intent(ctx, TodoWidget::class.java)
                    .setAction(ACTION_SWITCH)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
                imm
            )
            rv.setOnClickPendingIntent(R.id.w_switch, switch)
            return rv
        }
    }
}
