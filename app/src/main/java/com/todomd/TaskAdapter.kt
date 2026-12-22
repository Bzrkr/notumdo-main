package com.todomd

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.ImageSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Collections

enum class Mode { PLANNED, DONE, TRASH }

class TaskAdapter(
    private val ctx: Context,
    var mode: Mode,
    private val onCheck: (TaskListItem) -> Unit,
    private val onStar: (TaskListItem) -> Unit,
    private val onOpen: (TaskListItem) -> Unit,
    private val onEmptyChanged: ((Boolean) -> Unit)? = null
) : RecyclerView.Adapter<TaskAdapter.VH>() {

    private var items: MutableList<TaskListItem> = mutableListOf()
    private var highlightQuery: String = ""
    private var today: LocalDate = LocalDate.now()
    private var now: LocalDateTime = LocalDateTime.now()

    private val eventNormalIcon: Drawable by lazy { createSmallIcon(R.drawable.ic_event, Pal.DIM) }
    private val eventOverdueIcon: Drawable by lazy { createSmallIcon(R.drawable.ic_event, Pal.ACCENT_COLOR) }
    private val alarmNormalIcon: Drawable by lazy { createSmallIcon(R.drawable.ic_alarm, Pal.DIM) }
    private val alarmOverdueIcon: Drawable by lazy { createSmallIcon(R.drawable.ic_alarm, Pal.ACCENT_COLOR) }
    private val repeatIcon: Drawable by lazy { createSmallIcon(R.drawable.ic_repeat, Pal.DIM) }

    private fun createSmallIcon(res: Int, color: Int): Drawable {
        val d = ctx.getDrawable(res)!!.mutate()
        d.setTint(color)
        val s = ctx.dp(13)
        d.setBounds(0, 0, s, s)
        return d
    }

    fun set(list: List<TaskListItem>, query: String = "") {
        val newQuery = query.trim()
        val queryChanged = newQuery != highlightQuery
        val newToday = LocalDate.now()
        val dateChanged = newToday != today
        highlightQuery = newQuery
        today = newToday
        now = LocalDateTime.now()

        if (items.isEmpty() || queryChanged || dateChanged) {
            items = list.toMutableList()
            notifyDataSetChanged()
        } else {
            val oldItems = ArrayList(items)
            val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize(): Int = oldItems.size
                override fun getNewListSize(): Int = list.size
                override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                    oldItems[oldItemPosition].id == list[newItemPosition].id
                override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                    oldItems[oldItemPosition] == list[newItemPosition]
            })
            items = list.toMutableList()
            diff.dispatchUpdatesTo(this)
        }
        onEmptyChanged?.invoke(items.isEmpty())
    }

    fun append(more: List<TaskListItem>) {
        if (more.isEmpty()) return
        val start = items.size
        items.addAll(more)
        notifyItemRangeInserted(start, more.size)
        onEmptyChanged?.invoke(items.isEmpty())
    }

    fun itemAt(position: Int): TaskListItem = items[position]

    fun removeAt(position: Int): TaskListItem {
        val removed = items.removeAt(position)
        notifyItemRemoved(position)
        onEmptyChanged?.invoke(items.isEmpty())
        return removed
    }

    fun moveItem(from: Int, to: Int) {
        if (from == to || from !in items.indices || to !in items.indices) return
        if (from < to) {
            for (i in from until to) Collections.swap(items, i, i + 1)
        } else {
            for (i in from downTo to + 1) Collections.swap(items, i, i - 1)
        }
        notifyItemMoved(from, to)
    }

    fun currentIds(): List<String> = items.map { it.id }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH = VH(FrameLayout(ctx))

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(items[position])
    }

    inner class VH(val wrap: FrameLayout) : RecyclerView.ViewHolder(wrap) {
        val card = LinearLayout(ctx)
        val check = ImageView(ctx)
        val title = TextView(ctx).apply {
            textSize = 16f
            typeface = Pal.FONT_MEDIUM
            setTextColor(Pal.TEXT)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(ctx.dp(3).toFloat(), 1f)
        }
        val sub = ctx.label("", 12f, Pal.DIM, mono = true)
        val tagFlow = FlowRow(ctx, hGapDp = 6, vGapDp = 5).apply {
            setPadding(0, ctx.dp(5), 0, ctx.dp(5))
            visibility = View.GONE
        }
        val extra = ctx.label("", 11f, Pal.DIM, mono = true)
        val star = ImageView(ctx)
        var task: TaskListItem? = null

        init {
            wrap.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            wrap.setPadding(0, 0, 0, 0)

            card.orientation = LinearLayout.HORIZONTAL
            card.gravity = Gravity.TOP
            card.setPadding(ctx.dp(16), ctx.dp(6), ctx.dp(16), ctx.dp(6))
            card.foreground = ctx.ripple()
            card.isClickable = true
            card.setOnClickListener { task?.let(onOpen) }

            check.setPadding(ctx.dp(10), ctx.dp(6), ctx.dp(10), ctx.dp(10))
            check.layoutParams = LinearLayout.LayoutParams(ctx.dp(40), ctx.dp(40)).apply {
                topMargin = ctx.dp(2)
            }
            check.setOnClickListener { task?.let(onCheck) }

            star.setPadding(ctx.dp(10), ctx.dp(6), ctx.dp(10), ctx.dp(10))
            star.layoutParams = LinearLayout.LayoutParams(ctx.dp(40), ctx.dp(40)).apply {
                topMargin = ctx.dp(2)
            }
            star.setOnClickListener { task?.let(onStar) }

            sub.maxLines = 1
            sub.ellipsize = TextUtils.TruncateAt.END

            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ctx.dp(8), ctx.dp(8), ctx.dp(8), ctx.dp(6))
            }
            col.addView(title)
            col.addView(sub)
            col.addView(tagFlow, LinearLayout.LayoutParams(MATCH, WRAP))
            col.addView(extra)

            card.addView(check)
            card.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            card.addView(star)

            val rootCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
            }
            rootCol.addView(card, LinearLayout.LayoutParams(MATCH, WRAP))
            val lineDivider = View(ctx).apply {
                setBackgroundColor(Pal.DIVIDER)
            }
            rootCol.addView(lineDivider, LinearLayout.LayoutParams(MATCH, ctx.dp(1)).apply {
                setMargins(ctx.dp(64), 0, ctx.dp(16), 0)
            })

            wrap.addView(rootCol, FrameLayout.LayoutParams(MATCH, WRAP))
        }

        fun bind(t: TaskListItem) {
            task = t
            val isDone = mode == Mode.DONE || (mode == Mode.TRASH && t.completed != null)
            title.strike(isDone)
            title.setTextColor(if (isDone) Pal.DONE else Pal.TEXT)

            if (highlightQuery.isNotEmpty()) {
                title.text = highlightText(t.title, highlightQuery, Pal.ACCENT_COLOR)
            } else {
                title.text = t.title
            }

            when (mode) {
                Mode.PLANNED -> {
                    check.setImageResource(R.drawable.ring)
                    check.clearColorFilter()
                }
                Mode.DONE -> {
                    check.setImageResource(R.drawable.circle_done)
                    check.clearColorFilter()
                }
                Mode.TRASH -> {
                    check.setImageResource(R.drawable.ic_undo)
                    check.setColorFilter(Pal.DIM)
                }
            }

            val subText = subline(t)
            if (subText.isEmpty()) {
                sub.visibility = View.GONE
            } else {
                sub.visibility = View.VISIBLE
                sub.text = subText
            }

            if (t.tags.isEmpty()) {
                tagFlow.visibility = View.GONE
            } else {
                tagFlow.visibility = View.VISIBLE
                for (i in t.tags.indices) {
                    val pill = if (i < tagFlow.childCount) {
                        (tagFlow.getChildAt(i) as TextView).apply { visibility = View.VISIBLE }
                    } else {
                        ctx.label("", 11.5f, Pal.TAG_TEXT, mono = true).apply {
                            background = ctx.roundBg(Pal.TAG_BG, 4)
                            setPadding(ctx.dp(6), ctx.dp(2), ctx.dp(6), ctx.dp(2))
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            tagFlow.addView(this)
                        }
                    }
                    pill.text = "#${t.tags[i]}"
                }
                for (i in t.tags.size until tagFlow.childCount) {
                    tagFlow.getChildAt(i).visibility = View.GONE
                }
            }

            val c = t.completed
            val snippet = t.matchSnippet
            val matchSnippet = if (highlightQuery.isNotEmpty() && snippet != null) {
                highlightText(snippet, highlightQuery, Pal.ACCENT_COLOR)
            } else null

            if (matchSnippet != null) {
                extra.visibility = View.VISIBLE
                if (mode == Mode.DONE && c != null) {
                    val sb = SpannableStringBuilder("Выполнено: ${Fmt.dateTime(c, today.year)} · ")
                    sb.append(matchSnippet)
                    extra.text = sb
                } else {
                    extra.text = matchSnippet
                }
            } else if (mode == Mode.DONE && c != null) {
                extra.visibility = View.VISIBLE
                extra.text = "Выполнено: " + Fmt.dateTime(c, today.year)
            } else {
                extra.visibility = View.GONE
            }

            if (mode == Mode.TRASH) {
                star.visibility = View.GONE
            } else {
                star.visibility = View.VISIBLE
                star.alpha = if (mode == Mode.DONE) 0.6f else 1f
                if (t.starred) {
                    star.setImageResource(R.drawable.ic_star_filled)
                    star.setColorFilter(Pal.STAR)
                } else {
                    star.setImageResource(R.drawable.ic_star)
                    star.setColorFilter(Pal.STAR_INACTIVE)
                }
            }
        }
    }

    private fun subline(t: TaskListItem): CharSequence {
        val sb = SpannableStringBuilder()
        val d = t.due
        if (d != null) {
            val overdue = d.isBefore(today)
            val color = if (overdue) Pal.ACCENT_COLOR else Pal.DIM
            appendCachedIcon(sb, if (overdue) eventOverdueIcon else eventNormalIcon)
            val start = sb.length
            sb.append(" ").append(Fmt.date(d, today))
            sb.setSpan(ForegroundColorSpan(color), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (t.stepsTotal > 0) {
            if (sb.isNotEmpty()) sb.append("  ")
            sb.append("${t.stepsDone}/${t.stepsTotal}")
        }
        val rem = t.remindAt
        if (rem != null && mode != Mode.DONE) {
            if (sb.isNotEmpty()) sb.append("  ")
            val overdue = mode == Mode.PLANNED && rem.isBefore(now)
            val color = if (overdue) Pal.ACCENT_COLOR else Pal.DIM
            appendCachedIcon(sb, if (overdue) alarmOverdueIcon else alarmNormalIcon)
            val start = sb.length
            sb.append(" ").append(Fmt.reminderShort(rem, today))
            sb.setSpan(ForegroundColorSpan(color), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (t.hasRepeat && mode != Mode.DONE) {
            if (sb.isNotEmpty()) sb.append("  ")
            appendCachedIcon(sb, repeatIcon)
        }
        return sb
    }

    private fun appendCachedIcon(sb: SpannableStringBuilder, d: Drawable) {
        val start = sb.length
        sb.append(" ")
        sb.setSpan(ImageSpan(d, ImageSpan.ALIGN_BOTTOM), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun highlightText(source: String, query: String, highlightColor: Int): CharSequence {
        if (query.isEmpty() || source.isEmpty()) return source
        val spannable = SpannableStringBuilder(source)
        var startIndex = 0
        val lowerSource = source.lowercase()
        val lowerQuery = query.lowercase()
        val queryLen = query.length
        while (startIndex < source.length) {
            val index = lowerSource.indexOf(lowerQuery, startIndex)
            if (index == -1) break
            val spanEnd = (index + queryLen).coerceAtMost(spannable.length)
            if (index < spanEnd) {
                spannable.setSpan(
                    ForegroundColorSpan(highlightColor),
                    index,
                    spanEnd,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            startIndex = index + queryLen
        }
        return spannable
    }
}
