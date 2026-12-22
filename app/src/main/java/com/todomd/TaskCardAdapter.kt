package com.todomd

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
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

/**
 * Карточный адаптер списка задач с разделителями по датам, прогресс-баром подзадач,
 * бейджами метаданных и сворачиваемым блоком «Выполнено сегодня».
 */
class TaskCardAdapter(
    private val ctx: Context,
    private val onCheck: (TaskListItem, Boolean) -> Unit,
    private val onOpen: (TaskListItem) -> Unit,
    private val onToggleCompleted: () -> Unit,
    private val onEmptyChanged: (Boolean) -> Unit,
    /** Нажатие на флажок важности справа. */
    private val onFlag: ((TaskListItem) -> Unit)? = null,
    /** Нажатие на заголовок секции (свернуть/развернуть). */
    private val onToggleSection: ((String) -> Unit)? = null,
    /** Нажатие на действие в заголовке секции (например, «Перенести»). */
    private val onHeaderAction: ((String) -> Unit)? = null
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    sealed class Row {
        /** Заголовок секции: «ПРОСРОЧЕНО», «СЕГОДНЯ · 2 ДЕКАБРЯ» и т.д. */
        data class DateHeader(
            val label: String,
            val overdue: Boolean = false,
            val key: String = label,
            val collapsed: Boolean = false,
            /** Стиль календаря: обычный регистр, серый заголовок, стрелка справа. */
            val calendar: Boolean = false,
            /** Текст действия справа от заголовка («Перенести»). */
            val action: String? = null
        ) : Row()
        data class TaskCard(
            val item: TaskListItem,
            val listMeta: CustomList?,
            val isCompletedRow: Boolean = false,
            val showDueChip: Boolean = false
        ) : Row()
        data class CompletedHeader(val count: Int, val expanded: Boolean) : Row()
    }

    companion object {
        private const val TYPE_DATE = 0
        private const val TYPE_TASK = 1
        private const val TYPE_COMPLETED_HEADER = 2

        private val COL_RING_DEFAULT = Pal.DIM
    }

    private val rows = mutableListOf<Row>()
    private var highlightQuery: String = ""
    private var today: LocalDate = LocalDate.now()

    fun submit(newRows: List<Row>, query: String = "") {
        val cleanQuery = query.trim()
        val queryChanged = cleanQuery != highlightQuery
        val newToday = LocalDate.now()
        val dateChanged = newToday != today
        highlightQuery = cleanQuery
        today = newToday

        if (rows.isEmpty() || queryChanged || dateChanged) {
            rows.clear()
            rows.addAll(newRows)
            notifyDataSetChanged()
        } else {
            val oldRows = ArrayList(rows)
            val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize(): Int = oldRows.size
                override fun getNewListSize(): Int = newRows.size

                override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                    val o = oldRows[oldItemPosition]
                    val n = newRows[newItemPosition]
                    return when {
                        o is Row.DateHeader && n is Row.DateHeader -> o.key == n.key
                        o is Row.CompletedHeader && n is Row.CompletedHeader -> true
                        o is Row.TaskCard && n is Row.TaskCard -> o.item.id == n.item.id
                        else -> false
                    }
                }

                override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                    return oldRows[oldItemPosition] == newRows[newItemPosition]
                }
            })
            rows.clear()
            rows.addAll(newRows)
            diff.dispatchUpdatesTo(this)
        }
        val hasAny = rows.any { it is Row.TaskCard || it is Row.CompletedHeader }
        onEmptyChanged(!hasAny)
    }

    fun appendTaskCards(extra: List<Row.TaskCard>) {
        if (extra.isEmpty()) return
        val start = rows.size
        rows.addAll(extra)
        notifyItemRangeInserted(start, extra.size)
        onEmptyChanged(false)
    }

    fun rowAt(position: Int): Row? = rows.getOrNull(position)

    /** Позиция заголовка секции с ключом [key] или -1. */
    fun headerPosition(key: String): Int =
        rows.indexOfFirst { it is Row.DateHeader && it.key == key }

    /** Ключ ближайшего заголовка секции на позиции [position] или выше. */
    fun headerKeyAtOrBefore(position: Int): String? {
        var i = minOf(position, rows.lastIndex)
        while (i >= 0) {
            (rows[i] as? Row.DateHeader)?.let { return it.key }
            i--
        }
        return null
    }

    private var flashKey: String? = null

    /** Кратко подсвечивает заголовок секции. */
    fun flashHeader(key: String) {
        val old = headerPosition(flashKey ?: "")
        flashKey = key
        if (old >= 0) notifyItemChanged(old)
        val pos = headerPosition(key)
        if (pos >= 0) notifyItemChanged(pos)
    }

    fun clearFlash() {
        val old = headerPosition(flashKey ?: "")
        flashKey = null
        if (old >= 0) notifyItemChanged(old)
    }

    fun activeTaskAt(position: Int): TaskListItem? {
        val r = rows.getOrNull(position) as? Row.TaskCard ?: return null
        return if (r.isCompletedRow) null else r.item
    }

    fun canDrag(fromPos: Int, toPos: Int): Boolean {
        val a = rows.getOrNull(fromPos) as? Row.TaskCard ?: return false
        val b = rows.getOrNull(toPos) as? Row.TaskCard ?: return false
        return !a.isCompletedRow && !b.isCompletedRow
    }

    fun moveItem(fromPos: Int, toPos: Int) {
        if (!canDrag(fromPos, toPos)) return
        val moved = rows.removeAt(fromPos)
        rows.add(toPos, moved)
        notifyItemMoved(fromPos, toPos)
    }

    fun removeAt(position: Int) {
        if (position !in rows.indices) return
        rows.removeAt(position)
        notifyItemRemoved(position)
        val hasAny = rows.any { it is Row.TaskCard || it is Row.CompletedHeader }
        onEmptyChanged(!hasAny)
    }

    fun activeTaskIds(): List<String> =
        rows.mapNotNull { (it as? Row.TaskCard)?.takeIf { c -> !c.isCompletedRow }?.item?.id }

    override fun getItemCount(): Int = rows.size

    override fun getItemViewType(position: Int): Int = when (rows[position]) {
        is Row.DateHeader -> TYPE_DATE
        is Row.TaskCard -> TYPE_TASK
        is Row.CompletedHeader -> TYPE_COMPLETED_HEADER
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder = when (viewType) {
        TYPE_DATE -> DateVH.create(ctx, onToggleSection, onHeaderAction)
        TYPE_COMPLETED_HEADER -> CompletedHeaderVH.create(ctx, onToggleCompleted)
        else -> TaskVH.create(ctx, onCheck, onOpen, onFlag)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.DateHeader -> (holder as DateVH).bind(row, row.key == flashKey)
            is Row.CompletedHeader -> (holder as CompletedHeaderVH).bind(row.count, row.expanded)
            is Row.TaskCard -> (holder as TaskVH).bind(row, highlightQuery, today)
        }
    }

    // --- Заголовок секции: точка (просрочено) + текст + стрелка ---

    private class DateVH(
        itemView: View,
        val dot: View,
        val title: TextView,
        val spacer: View,
        val action: TextView,
        val chevron: ImageView
    ) : RecyclerView.ViewHolder(itemView) {
        var key: String? = null

        fun bind(row: Row.DateHeader, flash: Boolean = false) {
            key = row.key
            val ctx = itemView.context
            val color = when {
                row.overdue -> Pal.RED
                row.calendar -> Pal.DIM
                else -> Pal.LINK_BLUE
            }
            dot.visibility = if (row.overdue) View.VISIBLE else View.GONE
            (dot.background as? GradientDrawable)?.setColor(Pal.RED)
            title.text = if (row.calendar) row.label else row.label.uppercase()
            title.textSize = if (row.calendar) 15f else 13f
            title.typeface = if (row.calendar && !row.overdue) Typeface.DEFAULT else Typeface.DEFAULT_BOLD
            title.setTextColor(color)
            spacer.visibility = if (row.calendar) View.VISIBLE else View.GONE
            action.visibility = if (row.action != null) View.VISIBLE else View.GONE
            action.text = row.action.orEmpty()
            chevron.setColorFilter(if (row.overdue) Pal.RED else if (row.calendar) Pal.TEXT else color)
            chevron.rotation = when {
                row.calendar -> if (row.collapsed) 0f else 180f
                else -> if (row.collapsed) -90f else 0f
            }
            itemView.background = if (flash) ctx.roundBg(Pal.TASK_CHIP_BG, 12) else null
        }

        companion object {
            fun create(ctx: Context, onToggle: ((String) -> Unit)?, onAction: ((String) -> Unit)?): DateVH {
                val row = LinearLayout(ctx).apply {
                    layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(ctx.dp(18), ctx.dp(8), ctx.dp(16), ctx.dp(10))
                }
                val dot = View(ctx).apply { background = ctx.circleBg(Pal.RED) }
                val title = TextView(ctx).apply {
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    letterSpacing = 0.02f
                    maxLines = 1
                }
                val spacer = View(ctx)
                val action = TextView(ctx).apply {
                    textSize = 15f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Pal.RED)
                    setPadding(0, ctx.dp(4), ctx.dp(6), ctx.dp(4))
                }
                val chevron = ImageView(ctx).apply { setImageResource(R.drawable.ic_chevron_down) }
                row.addView(dot, LinearLayout.LayoutParams(ctx.dp(6), ctx.dp(6)).apply { marginEnd = ctx.dp(8) })
                row.addView(title, LinearLayout.LayoutParams(WRAP, WRAP))
                row.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))
                row.addView(action, LinearLayout.LayoutParams(WRAP, WRAP))
                row.addView(chevron, LinearLayout.LayoutParams(ctx.dp(16), ctx.dp(16)).apply { marginStart = ctx.dp(4) })
                val vh = DateVH(row, dot, title, spacer, action, chevron)
                if (onAction != null) action.setOnClickListener { vh.key?.let(onAction) }
                if (onToggle != null) {
                    row.isClickable = true
                    row.setOnClickListener { vh.key?.let(onToggle) }
                }
                return vh
            }
        }
    }

    // --- Свернутая плашка «Выполнено сегодня (N)» ---

    private class CompletedHeaderVH(
        itemView: View,
        val title: TextView,
        val chevron: ImageView
    ) : RecyclerView.ViewHolder(itemView) {
        fun bind(count: Int, expanded: Boolean) {
            title.text = "Выполнено сегодня ($count)"
            chevron.rotation = if (expanded) 180f else 0f
        }

        companion object {
            fun create(ctx: Context, onToggle: () -> Unit): CompletedHeaderVH {
                val outer = FrameLayout(ctx).apply {
                    layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
                    setPadding(ctx.dp(12), 0, ctx.dp(12), ctx.dp(12))
                }
                val card = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = ctx.roundBg(Pal.TASK_CARD, 16)
                    foreground = ctx.ripple()
                    setPadding(ctx.dp(14), ctx.dp(14), ctx.dp(16), ctx.dp(14))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { onToggle() }
                }
                val badge = FrameLayout(ctx).apply { background = ctx.circleBg(Pal.GREEN_TINT_BG) }
                badge.addView(ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_check_bold)
                    setColorFilter(Pal.GREEN_FILL)
                }, FrameLayout.LayoutParams(ctx.dp(13), ctx.dp(13), Gravity.CENTER))
                val title = TextView(ctx).apply {
                    textSize = 15.5f
                    setTextColor(Pal.DIM)
                    typeface = Typeface.DEFAULT_BOLD
                }
                val chevron = ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_chevron_down)
                    setColorFilter(Pal.DIM)
                }
                card.addView(badge, LinearLayout.LayoutParams(ctx.dp(24), ctx.dp(24)))
                card.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ctx.dp(12) })
                card.addView(chevron, LinearLayout.LayoutParams(ctx.dp(18), ctx.dp(18)))
                outer.addView(card, FrameLayout.LayoutParams(MATCH, WRAP))
                return CompletedHeaderVH(outer, title, chevron)
            }
        }
    }

    // --- Единая карточка задачи (все View создаются один раз и переключаются видимостью) ---

    private class TaskVH(
        val outer: FrameLayout,
        val card: LinearLayout,
        val checkCircle: FrameLayout,
        val checkGlyph: ImageView,
        val title: TextView,
        val noteView: TextView,
        val progressRow: LinearLayout,
        val progressFill: View,
        val progressText: TextView,
        val metaRow: FlowRow,
        val listChip: TextView,
        val inboxChip: TextView,
        val dateMeta: LinearLayout,
        val dateIcon: ImageView,
        val dateText: TextView,
        val timeMeta: LinearLayout,
        val timeIcon: ImageView,
        val timeText: TextView,
        val attachChip: LinearLayout,
        val attachLabel: TextView,
        val repeatIcon: ImageView,
        val tagChip1: TextView,
        val tagChip2: TextView,
        val flag: ImageView,
        val completedCircleDrawable: GradientDrawable,
        val ringDrawable: GradientDrawable,
        val ringStrokePx: Int,
        val trackPx: Int,
        val minFillPx: Int
    ) : RecyclerView.ViewHolder(outer) {

        var boundItem: TaskListItem? = null
        var boundCompleted: Boolean = false

        fun bind(row: Row.TaskCard, query: String, today: LocalDate) {
            val item = row.item
            val completed = row.isCompletedRow || item.completed != null
            boundItem = item
            boundCompleted = completed

            val due = item.due ?: item.remindAt?.toLocalDate()
            val now = java.time.LocalDateTime.now()
            val overdue = !completed && ((due != null && due.isBefore(today)) ||
                (item.remindAt != null && item.remindAt.isBefore(now)))
            val isToday = !completed && due == today
            val urgent = overdue || (isToday && item.remindAt != null)

            card.alpha = if (completed) 0.6f else 1f

            // Чекбокс: красный — просрочено/срочно, синий — сегодня, серый — остальное
            if (completed) {
                if (checkCircle.background !== completedCircleDrawable) checkCircle.background = completedCircleDrawable
                checkGlyph.visibility = View.VISIBLE
            } else {
                ringDrawable.setStroke(ringStrokePx, when {
                    overdue -> Pal.RED
                    isToday -> Pal.BLUE
                    else -> COL_RING_DEFAULT
                })
                if (checkCircle.background !== ringDrawable) checkCircle.background = ringDrawable
                checkGlyph.visibility = View.GONE
            }

            title.text = highlightText(item.title, query)
            title.setTextColor(if (completed) Pal.DONE else Pal.TEXT)
            title.strike(completed)

            val secondaryText = when {
                !item.matchSnippet.isNullOrBlank() -> item.matchSnippet
                !completed && item.notePreview.isNotBlank() -> item.notePreview
                else -> ""
            }
            if (secondaryText.isNotEmpty()) {
                noteView.visibility = View.VISIBLE
                noteView.text = if (!item.matchSnippet.isNullOrBlank()) highlightText(secondaryText, query) else secondaryText
            } else {
                noteView.visibility = View.GONE
            }

            // Прогресс подзадач
            if (!completed && item.stepsTotal > 0) {
                progressRow.visibility = View.VISIBLE
                val ratio = (item.stepsDone.toFloat() / item.stepsTotal.toFloat()).coerceIn(0f, 1f)
                val fillPx = if (item.stepsDone == 0) 0 else (trackPx * ratio).toInt().coerceAtLeast(minFillPx)
                val lp = progressFill.layoutParams
                if (lp.width != fillPx) {
                    lp.width = fillPx
                    progressFill.layoutParams = lp
                }
                progressFill.visibility = if (fillPx > 0) View.VISIBLE else View.GONE
                progressText.text = Fmt.pluralSubtasks(item.stepsDone, item.stepsTotal)
            } else {
                progressRow.visibility = View.GONE
            }

            // Метаданные: список · дата · время · вложения · повтор · теги
            val meta = row.listMeta
            if (meta != null) {
                listChip.text = meta.name
                listChip.visibility = View.VISIBLE
                inboxChip.visibility = View.GONE
            } else {
                listChip.visibility = View.GONE
                inboxChip.visibility = View.VISIBLE
            }

            if (due != null) {
                val c = if (overdue) Pal.RED else Pal.DIM
                dateText.text = Fmt.date(due, today)
                dateText.setTextColor(c)
                dateIcon.setColorFilter(c)
                dateMeta.visibility = View.VISIBLE
            } else {
                dateMeta.visibility = View.GONE
            }

            val rem = item.remindAt
            if (rem != null && !completed) {
                val c = if (urgent) Pal.RED else Pal.DIM
                timeText.text = Fmt.timeOnly(rem)
                timeText.setTextColor(c)
                timeText.typeface = if (urgent) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                timeIcon.setColorFilter(c)
                timeMeta.visibility = View.VISIBLE
            } else {
                timeMeta.visibility = View.GONE
            }

            if (item.attachmentsCount > 0) {
                attachLabel.text = item.attachmentsCount.toString()
                attachChip.visibility = View.VISIBLE
            } else {
                attachChip.visibility = View.GONE
            }

            repeatIcon.visibility = if (item.hasRepeat) View.VISIBLE else View.GONE

            val tags = item.tags
            tagChip1.visibility = if (tags.isNotEmpty()) View.VISIBLE else View.GONE
            if (tags.isNotEmpty()) tagChip1.text = "#${tags[0]}"
            tagChip2.visibility = if (tags.size >= 2) View.VISIBLE else View.GONE
            if (tags.size >= 2) tagChip2.text = "#${tags[1]}"

            // Флажок важности: серый / оранжевый (важно) / красный (важно и срочно)
            flag.setColorFilter(when {
                !item.starred -> Pal.DIM
                urgent -> Pal.RED
                else -> Pal.ORANGE
            })
        }

        private fun highlightText(text: String, query: String): CharSequence {
            if (query.isEmpty()) return text
            val idx = text.indexOf(query, ignoreCase = true)
            if (idx < 0) return text
            val end = (idx + query.length).coerceAtMost(text.length)
            return SpannableString(text).apply {
                setSpan(BackgroundColorSpan(Pal.BLUE_BTN), idx, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(Pal.TEXT), idx, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }

        companion object {
            private fun chip(ctx: Context, bg: Int, color: Int, bold: Boolean): TextView = TextView(ctx).apply {
                textSize = 12.5f
                setTextColor(color)
                typeface = if (bold) Typeface.DEFAULT_BOLD else Pal.FONT_MEDIUM
                background = ctx.roundBg(bg, 8)
                setPadding(ctx.dp(8), 0, ctx.dp(8), 0)
                gravity = Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                visibility = View.GONE
            }

            /** Иконка + текст без плашки (дата, время). */
            private fun iconText(ctx: Context, iconRes: Int): Triple<LinearLayout, ImageView, TextView> {
                val iv = ImageView(ctx).apply { setImageResource(iconRes) }
                val tv = TextView(ctx).apply {
                    textSize = 12.5f
                    maxLines = 1
                }
                val box = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(ctx.dp(2), 0, ctx.dp(2), 0)
                    addView(iv, LinearLayout.LayoutParams(ctx.dp(14), ctx.dp(14)).apply { marginEnd = ctx.dp(5) })
                    addView(tv)
                    visibility = View.GONE
                }
                return Triple(box, iv, tv)
            }

            fun create(
                ctx: Context,
                onCheck: (TaskListItem, Boolean) -> Unit,
                onOpen: (TaskListItem) -> Unit,
                onFlag: ((TaskListItem) -> Unit)?
            ): TaskVH {
                val outer = FrameLayout(ctx).apply {
                    layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
                    setPadding(ctx.dp(12), 0, ctx.dp(12), ctx.dp(10))
                }
                val card = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = ctx.roundBg(Pal.TASK_CARD, 18)
                    foreground = ctx.ripple()
                    setPadding(ctx.dp(4), ctx.dp(13), ctx.dp(4), ctx.dp(13))
                    isClickable = true
                    isFocusable = true
                }

                val checkHit = FrameLayout(ctx).apply {
                    isClickable = true
                    isFocusable = true
                }
                val checkCircle = FrameLayout(ctx)
                val checkGlyph = ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_check_bold)
                    setColorFilter(Pal.TEXT)
                    visibility = View.GONE
                }
                checkCircle.addView(checkGlyph, FrameLayout.LayoutParams(ctx.dp(12), ctx.dp(12), Gravity.CENTER))
                checkHit.addView(checkCircle, FrameLayout.LayoutParams(ctx.dp(20), ctx.dp(20), Gravity.CENTER))

                val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                val title = TextView(ctx).apply {
                    textSize = 17f
                    setTextColor(Pal.TEXT)
                    typeface = Typeface.DEFAULT_BOLD
                    setLineSpacing(0f, 1.12f)
                }
                val noteView = TextView(ctx).apply {
                    textSize = 14f
                    setTextColor(Pal.DIM)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setLineSpacing(0f, 1.12f)
                    visibility = View.GONE
                }

                val progressRow = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    visibility = View.GONE
                }
                val progressTrack = FrameLayout(ctx).apply { background = ctx.roundBg(Pal.GREEN_TRACK, 3) }
                val progressFill = View(ctx).apply { background = ctx.roundBg(Pal.GREEN_FILL, 3) }
                progressTrack.addView(progressFill, FrameLayout.LayoutParams(0, MATCH))
                val progressText = TextView(ctx).apply {
                    textSize = 13.5f
                    setTextColor(Pal.DIM)
                }
                progressRow.addView(progressTrack, LinearLayout.LayoutParams(ctx.dp(134), ctx.dp(6)))
                progressRow.addView(progressText, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ctx.dp(12) })

                val metaRow = FlowRow(ctx, hGapDp = 8, vGapDp = 6)
                val listChip = chip(ctx, Pal.TASK_CHIP_BG, Pal.TASK_CHIP_TEXT, bold = true)
                val inboxChip = chip(ctx, Pal.TAG_BG, Pal.TAG_TEXT, bold = true).apply { text = "Входящие" }
                val (dateMeta, dateIcon, dateText) = iconText(ctx, R.drawable.ic_calendar_line)
                val (timeMeta, timeIcon, timeText) = iconText(ctx, R.drawable.ic_alarm_clock)
                val attachLabel = TextView(ctx).apply {
                    textSize = 12.5f
                    setTextColor(Pal.TASK_CHIP_TEXT)
                    typeface = Typeface.DEFAULT_BOLD
                }
                val attachChip = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = ctx.roundBg(Pal.TASK_CHIP_BG, 10)
                    setPadding(ctx.dp(7), 0, ctx.dp(9), 0)
                    addView(ImageView(ctx).apply {
                        setImageResource(R.drawable.ic_attach)
                        setColorFilter(Pal.TASK_CHIP_TEXT)
                    }, LinearLayout.LayoutParams(ctx.dp(14), ctx.dp(14)).apply { marginEnd = ctx.dp(4) })
                    addView(attachLabel)
                    visibility = View.GONE
                }
                val repeatIcon = ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_repeat)
                    setColorFilter(Pal.DIM)
                    setPadding(0, ctx.dp(3), 0, ctx.dp(3))
                    visibility = View.GONE
                }
                val tagChip1 = chip(ctx, Pal.TAG_BG, Pal.TAG_TEXT, bold = false)
                val tagChip2 = chip(ctx, Pal.TAG_BG, Pal.TAG_TEXT, bold = false)

                val metaH = ctx.dp(22)
                for (v in listOf(listChip, inboxChip, dateMeta, timeMeta, attachChip)) {
                    metaRow.addView(v, ViewGroup.LayoutParams(WRAP, metaH))
                }
                metaRow.addView(repeatIcon, ViewGroup.LayoutParams(ctx.dp(16), metaH))
                metaRow.addView(tagChip1, ViewGroup.LayoutParams(WRAP, metaH))
                metaRow.addView(tagChip2, ViewGroup.LayoutParams(WRAP, metaH))

                col.addView(title, LinearLayout.LayoutParams(MATCH, WRAP))
                col.addView(noteView, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = ctx.dp(3) })
                col.addView(progressRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = ctx.dp(8) })
                col.addView(metaRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = ctx.dp(7) })

                val flag = ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_flag)
                    setColorFilter(Pal.DIM)
                    setPadding(ctx.dp(10), ctx.dp(10), ctx.dp(10), ctx.dp(10))
                    isClickable = onFlag != null
                    if (onFlag != null) background = ctx.ripple()
                }

                card.addView(checkHit, LinearLayout.LayoutParams(ctx.dp(44), ctx.dp(44)))
                card.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ctx.dp(2) })
                card.addView(flag, LinearLayout.LayoutParams(ctx.dp(44), ctx.dp(44)))
                outer.addView(card, FrameLayout.LayoutParams(MATCH, WRAP))

                val strokePx = (1.8f * ctx.resources.displayMetrics.density + 0.5f).toInt().coerceAtLeast(2)
                val vh = TaskVH(
                    outer = outer, card = card, checkCircle = checkCircle, checkGlyph = checkGlyph,
                    title = title, noteView = noteView,
                    progressRow = progressRow, progressFill = progressFill, progressText = progressText,
                    metaRow = metaRow, listChip = listChip, inboxChip = inboxChip,
                    dateMeta = dateMeta, dateIcon = dateIcon, dateText = dateText,
                    timeMeta = timeMeta, timeIcon = timeIcon, timeText = timeText,
                    attachChip = attachChip, attachLabel = attachLabel, repeatIcon = repeatIcon,
                    tagChip1 = tagChip1, tagChip2 = tagChip2, flag = flag,
                    completedCircleDrawable = ctx.circleBg(Pal.GREEN_FILL),
                    ringDrawable = ctx.ringCircleBg(COL_RING_DEFAULT, 1.8f),
                    ringStrokePx = strokePx,
                    trackPx = ctx.dp(134),
                    minFillPx = ctx.dp(8)
                )
                card.setOnClickListener { vh.boundItem?.let(onOpen) }
                checkHit.setOnClickListener { vh.boundItem?.let { onCheck(it, vh.boundCompleted) } }
                if (onFlag != null) flag.setOnClickListener { vh.boundItem?.let(onFlag) }
                return vh
            }
        }
    }
}
