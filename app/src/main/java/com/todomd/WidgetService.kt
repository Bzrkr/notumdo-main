package com.todomd

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import kotlinx.coroutines.runBlocking
import java.time.LocalDate

class WidgetService : RemoteViewsService() {

    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        return Factory(applicationContext, id)
    }

    private class Factory(private val ctx: Context, private val widgetId: Int) : RemoteViewsFactory {
        private var items: List<TaskListItem> = emptyList()
        private var done = false
        private var today: LocalDate = LocalDate.now()

        override fun onCreate() {}

        override fun onDataSetChanged() {
            done = TodoWidget.isDone(ctx, widgetId)
            today = LocalDate.now()
            val store = Store.get(ctx)
            items = runBlocking { store.widgetItems(done) }
        }

        override fun onDestroy() {}

        override fun getCount(): Int = items.size

        override fun getViewAt(position: Int): RemoteViews? {
            val t = items.getOrNull(position) ?: return null
            val rv = RemoteViews(ctx.packageName, R.layout.widget_item)
            val isPending = TodoWidget.isPending(t.id)
            val visuallyDone = if (done) !isPending else isPending

            val title: CharSequence = if (visuallyDone) {
                SpannableString(t.title).apply {
                    setSpan(StrikethroughSpan(), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            } else t.title
            rv.setTextViewText(R.id.w_item_title, title)
            rv.setTextColor(R.id.w_item_title, if (visuallyDone) Pal.DONE else Pal.TEXT)

            val d = t.due
            val sb = StringBuilder("Задачи")
            if (t.stepsTotal > 0) sb.append(" · ✓ ${t.stepsDone}/${t.stepsTotal}")
            if (d != null) sb.append(" · ").append(Fmt.date(d, today))
            val c = t.completed
            if (done && c != null) sb.append("\nВыполнено: ").append(Fmt.dateTime(c, today.year))
            rv.setTextViewText(R.id.w_item_sub, sb.toString())
            val overdue = d != null && d.isBefore(today)
            rv.setTextColor(R.id.w_item_sub, if (overdue) Pal.RED else Pal.DIM)

            val checkIcon = when {
                isPending && !done -> R.drawable.circle_done_active
                visuallyDone -> R.drawable.circle_done
                else -> R.drawable.ring
            }
            rv.setImageViewResource(R.id.w_check, checkIcon)
            rv.setImageViewResource(R.id.w_star, if (t.starred) R.drawable.ic_star_filled else R.drawable.ic_star)
            rv.setInt(R.id.w_star, "setColorFilter", if (t.starred) Pal.STAR else Pal.STAR_INACTIVE)
            rv.setViewVisibility(R.id.w_repeat, if (t.hasRepeat) android.view.View.VISIBLE else android.view.View.GONE)
            rv.setImageViewResource(R.id.w_repeat, R.drawable.ic_repeat)
            rv.setInt(R.id.w_repeat, "setColorFilter", Pal.DIM)

            rv.setOnClickFillInIntent(R.id.w_check, fill(t.id, if (done) "restore" else "done"))
            rv.setOnClickFillInIntent(R.id.w_star, fill(t.id, "star"))
            rv.setOnClickFillInIntent(R.id.w_text_col, fill(t.id, "open"))
            return rv
        }

        private fun fill(id: String, act: String) = Intent().putExtra("id", id).putExtra("act", act)

        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount(): Int = 1
        override fun getItemId(position: Int): Long =
            items.getOrNull(position)?.id?.hashCode()?.toLong() ?: position.toLong()

        override fun hasStableIds(): Boolean = true
    }
}
