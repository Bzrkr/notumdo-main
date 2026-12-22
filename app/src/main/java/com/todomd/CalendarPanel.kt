package com.todomd

import android.app.Activity
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Вкладка «Календарь»: строка месяца, трёхуровневая сетка ([CalendarGridView]) и лента задач по дням.
 * Выбранная дата синхронизирована в обе стороны: нажатие/прокрутка календаря прокручивает ленту,
 * прокрутка ленты переключает выбранную дату в календаре.
 */
class CalendarPanel(
    private val act: Activity,
    private val store: Store,
    private val listStore: ListStore,
    private val scope: CoroutineScope
) {
    companion object {
        private const val KEY_OVERDUE = "overdue"
        private const val FUTURE_DAYS = 60L
        private const val MAX_FUTURE_DAYS = 365L
        private const val BOTTOM_SPACE_DP = 128
        private val RU = Locale("ru")
        private val MONTH_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("LLLL yyyy", RU)
        private val DAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", RU)
    }

    val root = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

    val selectedDate: LocalDate get() = selected

    private var selected: LocalDate = LocalDate.now()
    private var scheduled: List<TaskListItem> = emptyList()
    private var loaded = false
    private var loadJob: Job? = null
    private val collapsed = mutableSetOf<String>()

    private val monthTv = act.label("", 19f, Pal.LINK_BLUE, bold = true)
    private val grid = CalendarGridView(act)
    private lateinit var adapter: TaskCardAdapter
    private val feed = RecyclerView(act)
    private val lm = LinearLayoutManager(act)
    private var userScrolling = false

    init {
        val monthRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(act.dp(20), act.dp(8), act.dp(20), act.dp(6))
            isClickable = true
            setOnClickListener { grid.toggle() }
            addView(monthTv)
            addView(ImageView(act).apply {
                setImageResource(R.drawable.ic_chevron_down)
                setColorFilter(Pal.LINK_BLUE)
                rotation = 180f
            }, LinearLayout.LayoutParams(act.dp(18), act.dp(18)).apply { marginStart = act.dp(4) })
        }
        root.addView(monthRow, LinearLayout.LayoutParams(MATCH, WRAP))
        root.addView(grid, LinearLayout.LayoutParams(MATCH, WRAP))

        adapter = TaskCardAdapter(
            ctx = act,
            onCheck = { item, _ -> complete(item) },
            onOpen = { act.startActivity(Intent(act, TaskActivity::class.java).putExtra("id", it.id)) },
            onToggleCompleted = {},
            onEmptyChanged = {},
            onFlag = { toggleStar(it) },
            onToggleSection = { key ->
                if (!collapsed.remove(key)) collapsed.add(key)
                render()
            },
            onHeaderAction = { key -> if (key == KEY_OVERDUE) confirmPostponeOverdue() }
        )
        feed.apply {
            layoutManager = lm
            adapter = this@CalendarPanel.adapter
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            setPadding(act.dp(16), 0, act.dp(16), act.dp(BOTTOM_SPACE_DP))
            itemAnimator = null
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                    userScrolling = when (newState) {
                        RecyclerView.SCROLL_STATE_DRAGGING -> true
                        RecyclerView.SCROLL_STATE_IDLE -> false
                        else -> userScrolling
                    }
                }

                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    if (userScrolling) syncSelectionFromFeed()
                }
            })
        }
        root.addView(feed, LinearLayout.LayoutParams(MATCH, 0, 1f))

        grid.onDateSelected = { date ->
            selected = date
            updateMonth()
            scrollToDate(date, flash = true)
        }
        updateMonth()
    }

    fun setBottomInset(px: Int) {
        feed.setPadding(act.dp(16), 0, act.dp(16), act.dp(BOTTOM_SPACE_DP) + px)
    }

    fun restoreDate(date: LocalDate) {
        selected = date
        grid.setSelectedExternal(date, animate = false)
        updateMonth()
    }

    fun reload() {
        loadJob?.cancel()
        loadJob = scope.launch {
            scheduled = store.scheduledListItems()
            val first = !loaded
            loaded = true
            val listMap = listStore.getListsById()
            grid.setData(
                scheduled.filter { it.due != null }.groupBy { it.due!! }.mapValues { (_, items) ->
                    items.map { mini(it, listMap) }
                }
            )
            render()
            if (first) feed.post { scrollToDate(selected, flash = false, smooth = false) }
        }
    }

    private fun mini(item: TaskListItem, listMap: Map<String, CustomList>) =
        CalendarGridView.Mini(item.title, item.listId?.let { listMap[it]?.badgeColor() } ?: Pal.BLUE)

    // ---------- лента ----------

    private fun dayLabel(d: LocalDate, today: LocalDate): String {
        val dow = d.dayOfWeek.getDisplayName(TextStyle.FULL, RU).replaceFirstChar { it.uppercase() }
        val suffix = when (d) {
            today -> " • Сегодня"
            today.plusDays(1) -> " • Завтра"
            else -> ""
        }
        return "$dow, ${DAY_FMT.format(d)}$suffix"
    }

    private fun render() {
        val today = LocalDate.now()
        val listMap = listStore.getListsById()
        val byDate = scheduled.filter { it.due != null && !it.due.isBefore(today) }.groupBy { it.due!! }
        val overdue = scheduled.filter { it.due != null && it.due.isBefore(today) }
        val lastDue = byDate.keys.maxOrNull() ?: today
        val end = maxOf(
            today.plusDays(FUTURE_DAYS),
            minOf(lastDue, today.plusDays(MAX_FUTURE_DAYS)),
            selected.plusDays(14)
        )
        fun card(item: TaskListItem) = TaskCardAdapter.Row.TaskCard(item, item.listId?.let { listMap[it] }, showDueChip = true)

        val rows = ArrayList<TaskCardAdapter.Row>()
        if (overdue.isNotEmpty()) {
            val isCollapsed = KEY_OVERDUE in collapsed
            rows += TaskCardAdapter.Row.DateHeader(
                "Просрочено", overdue = true, key = KEY_OVERDUE, collapsed = isCollapsed,
                calendar = true, action = "Перенести"
            )
            if (!isCollapsed) overdue.forEach { rows += card(it) }
        }
        var day = today
        while (!day.isAfter(end)) {
            val key = day.toString()
            val isCollapsed = key in collapsed
            rows += TaskCardAdapter.Row.DateHeader(dayLabel(day, today), key = key, collapsed = isCollapsed, calendar = true)
            if (!isCollapsed) byDate[day].orEmpty()
                .sortedBy { it.remindAt ?: LocalDateTime.MAX }
                .forEach { rows += card(it) }
            day = day.plusDays(1)
        }
        adapter.submit(rows)
    }

    private fun scrollToDate(date: LocalDate, flash: Boolean, smooth: Boolean = true) {
        val key = if (date.isBefore(LocalDate.now())) KEY_OVERDUE else date.toString()
        val pos = adapter.headerPosition(key).takeIf { it >= 0 } ?: adapter.headerPosition(LocalDate.now().toString())
        if (pos < 0) return
        if (smooth) {
            val scroller = object : LinearSmoothScroller(act) {
                override fun getVerticalSnapPreference() = SNAP_TO_START
                override fun calculateSpeedPerPixel(m: android.util.DisplayMetrics) = 70f / m.densityDpi
            }
            scroller.targetPosition = pos
            lm.startSmoothScroll(scroller)
        } else {
            lm.scrollToPositionWithOffset(pos, 0)
        }
        if (flash) {
            adapter.flashHeader(key)
            feed.removeCallbacks(clearFlash)
            feed.postDelayed(clearFlash, 1400)
        }
    }

    private val clearFlash = Runnable { adapter.clearFlash() }

    private fun syncSelectionFromFeed() {
        val pos = lm.findFirstVisibleItemPosition()
        if (pos < 0) return
        val key = adapter.headerKeyAtOrBefore(pos) ?: return
        if (key == KEY_OVERDUE) return
        val date = runCatching { LocalDate.parse(key) }.getOrNull() ?: return
        if (date == selected) return
        selected = date
        updateMonth()
        grid.setSelectedExternal(date)
    }

    private fun updateMonth() {
        monthTv.text = MONTH_FMT.format(selected).replaceFirstChar { it.uppercase() }
    }

    // ---------- действия ----------

    private fun complete(item: TaskListItem) {
        scope.launch {
            withContext(Dispatchers.IO) { store.complete(item.id) }
            act.paperToast("Задача завершена")
            reload()
        }
    }

    private fun toggleStar(item: TaskListItem) {
        scope.launch {
            withContext(Dispatchers.IO) { store.toggleStar(item.id) }
            reload()
        }
    }

    private fun confirmPostponeOverdue() {
        val today = LocalDate.now()
        val ids = scheduled.filter { it.due != null && it.due.isBefore(today) }.map { it.id }
        if (ids.isEmpty()) return
        PaperModal.confirm(
            ctx = act,
            title = "Перенести просроченные?",
            message = "Все просроченные задачи (${ids.size}) будут перенесены на сегодня.",
            confirmText = "Перенести",
            destructive = false
        ) {
            scope.launch {
                withContext(Dispatchers.IO) { ids.forEach { store.postponeTo(it, today) } }
                act.paperToast("Перенесено на сегодня")
                reload()
            }
        }
    }
}
