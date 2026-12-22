package com.todomd

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Единый экран поиска.
 * Без режима в extras — глобальный поиск («Везде», «Задачи», «Списки», «Теги», «Файлы»).
 * С EXTRA_MODE (и EXTRA_LIST_ID) — контекстный поиск в пределах выбранного списка («Задачи», «Теги», «Файлы»).
 */
class SearchActivity : Activity() {

    companion object {
        const val EXTRA_QUERY = "search_query"
        private const val DEBOUNCE_MS = 150L
        private const val MAX_TAG_CHIPS = 30
    }

    private enum class Tab(val label: String) {
        ALL("Везде"), TASKS("Задачи"), LISTS("Списки"), TAGS("Теги"), FILES("Файлы")
    }

    private class ListHit(val list: CustomList, val matches: List<String>, val count: Int)
    private class FileHit(val name: String, val sizeBytes: Long, val taskId: String, val taskTitle: String)
    private class TagHit(val tag: String, val count: Int)
    private class Results(
        val tasks: List<TaskListItem> = emptyList(),
        val lists: List<ListHit> = emptyList(),
        val files: List<FileHit> = emptyList(),
        val tags: List<TagHit> = emptyList(),
        val chipTags: List<String> = emptyList()
    )

    private lateinit var store: Store
    private lateinit var listStore: ListStore
    private lateinit var input: EditText
    private lateinit var clearBtn: View
    private lateinit var tabsRow: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var contentScroll: ScrollView
    private lateinit var navBar: BottomNavBar

    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var searchJob: Job? = null

    private var scopeMode: String? = null
    private var scopeListId: String? = null
    private var scopeTitle: String = ""
    private var tab = Tab.ALL
    private var tagFilter: String? = null
    private var results = Results()
    private var navInset = 0

    private val scoped get() = scopeMode != null
    private val query get() = input.text.toString().trim()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupSystemBars()
        store = Store.get(this)
        listStore = ListStore.get(this)
        scopeMode = intent.getStringExtra(TaskListActivity.EXTRA_MODE)
        scopeListId = intent.getStringExtra(TaskListActivity.EXTRA_LIST_ID)
        scopeTitle = intent.getStringExtra(TaskListActivity.EXTRA_TITLE).orEmpty()
        tab = if (scoped) Tab.TASKS else Tab.ALL

        val root = FrameLayout(this).apply { setBackgroundColor(Pal.BG) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))

        col.addView(buildTitle())
        col.addView(buildSearchRow())
        tabsRow = buildTabs()
        col.addView(tabsRow, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            setMargins(dp(16), dp(14), dp(16), dp(4))
        })

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(112))
        }
        contentScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(content, FrameLayout.LayoutParams(MATCH, WRAP))
        }
        col.addView(contentScroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        navBar = BottomNavBar(this) { t ->
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(MainActivity.EXTRA_TAB, t.name)
            )
            finish()
        }
        navBar.select(BottomTab.HOME)
        root.addView(navBar.view, FrameLayout.LayoutParams(MATCH, dp(64)).apply {
            gravity = Gravity.BOTTOM
            setMargins(dp(16), 0, dp(16), dp(14))
        })

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val imeShown = insets.isVisible(WindowInsetsCompat.Type.ime())
            col.setPadding(sys.left, sys.top, sys.right, if (imeShown) ime.bottom else 0)
            navInset = sys.bottom
            navBar.view.visibility = if (imeShown) View.GONE else View.VISIBLE
            (navBar.view.layoutParams as FrameLayout.LayoutParams).bottomMargin = dp(14) + navInset
            navBar.view.requestLayout()
            insets
        }
        setContentView(root)

        val initial = savedInstanceState?.getString(EXTRA_QUERY) ?: intent.getStringExtra(EXTRA_QUERY).orEmpty()
        if (initial.isNotEmpty()) {
            input.setText(initial)
            input.setSelection(initial.length)
        }
        input.requestFocus()
        showKeyboard(input)
        refresh(debounce = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXTRA_QUERY, input.text.toString())
    }

    override fun onResume() {
        super.onResume()
        if (::input.isInitialized) refresh(debounce = false)
    }

    override fun onDestroy() {
        super.onDestroy()
        uiScope.cancel()
    }

    // ==================== КАРКАС ====================

    private fun buildTitle(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.BOTTOM
        setPadding(dp(20), dp(14), dp(20), dp(4))
        addView(label("Поиск", 30f, Pal.TEXT, bold = true).apply { letterSpacing = -0.02f })
        if (scoped && scopeTitle.isNotEmpty()) {
            addView(label(scopeTitle, 15f, Pal.DIM).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(10), 0, 0, dp(5))
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
    }

    private fun buildSearchRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), 0)
        }
        row.addView(icon(R.drawable.ic_back, Pal.TEXT, box = 44, pad = 11) { finish() }.apply {
            background = circleBg(Pal.TASK_CARD)
        })

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundStrokeBg(Pal.INPUT_PILL_BG, Pal.BLUE_BTN, 1.5f, 24)
            setPadding(dp(14), 0, dp(8), 0)
        }
        box.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_search)
            setColorFilter(Pal.LINK_BLUE)
        }, LinearLayout.LayoutParams(dp(20), dp(20)))
        input = EditText(this).apply {
            hint = if (scoped) "Поиск в списке" else "Поиск"
            setTextColor(Pal.TEXT)
            setHintTextColor(Pal.SYNTAX)
            textSize = 17f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = null
            setPadding(dp(10), 0, dp(6), 0)
        }
        box.addView(input, LinearLayout.LayoutParams(0, MATCH, 1f))
        clearBtn = icon(R.drawable.ic_close, Pal.TEXT, box = 26, pad = 6) {
            input.text.clear()
            input.requestFocus()
            showKeyboard(input)
        }.apply {
            background = circleBg(Pal.TAG_BG)
            visibility = View.GONE
        }
        box.addView(clearBtn)
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                clearBtn.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                refresh()
            }
        })
        input.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard(input)
                true
            } else false
        }
        row.addView(box, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(10) })

        row.addView(label("Отмена", 16f, Pal.LINK_BLUE).apply {
            setPadding(dp(12), dp(10), dp(2), dp(10))
            setOnClickListener { finish() }
        })
        return row
    }

    private fun availableTabs(): List<Tab> =
        if (scoped) listOf(Tab.TASKS, Tab.TAGS, Tab.FILES) else Tab.values().toList()

    private fun buildTabs(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundBg(Pal.SEG_BG, 22)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        availableTabs().forEach { t ->
            bar.addView(TextView(this).apply {
                text = t.label
                tag = t
                textSize = 14f
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(dp(2), dp(9), dp(2), dp(9))
                setOnClickListener {
                    tab = t
                    styleTabs()
                    render()
                }
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        styleTabs(bar)
        return bar
    }

    private fun styleTabs(bar: LinearLayout = tabsRow) {
        for (i in 0 until bar.childCount) {
            val v = bar.getChildAt(i) as TextView
            val active = v.tag == tab
            v.background = if (active) roundBg(Pal.SEG_ACTIVE_BG, 18) else null
            v.setTextColor(if (active) Pal.SEG_ACTIVE_TEXT else Pal.SEG_TEXT)
            v.typeface = if (active) Pal.FONT_MEDIUM_BOLD else Typeface.DEFAULT
        }
    }

    // ==================== ПОИСК ====================

    private fun refresh(debounce: Boolean = true) {
        searchJob?.cancel()
        searchJob = uiScope.launch {
            if (debounce) delay(DEBOUNCE_MS)
            results = withContext(Dispatchers.IO) { compute(query) }
            render()
        }
    }

    private fun inScope(items: List<TaskListItem>): List<TaskListItem> = when (scopeMode) {
        null, TaskListActivity.MODE_ALL, TaskListActivity.MODE_DONE -> items
        TaskListActivity.MODE_SCHEDULED -> items.filter { it.due != null }
        TaskListActivity.MODE_INBOX -> items.filter { it.due == null && it.listId.isNullOrBlank() }
        TaskListActivity.MODE_STARRED -> items.filter { it.starred }
        TaskListActivity.MODE_CUSTOM -> items.filter { it.listId == scopeListId }
        TaskListActivity.MODE_TODAY -> LocalDate.now().let { today -> items.filter { it.due == today } }
        TaskListActivity.MODE_URGENT -> items.filter { it.remindAt != null }
        else -> items
    }

    private val includesDone get() =
        scopeMode == null || scopeMode == TaskListActivity.MODE_DONE || scopeMode == TaskListActivity.MODE_CUSTOM

    private suspend fun compute(q: String): Results {
        val plannedAll = inScope(store.plannedListItems())
        val bare = q.removePrefix("#")
        val tag = tagFilter

        val found: List<TaskListItem> = if (q.isNotEmpty()) {
            val planned = if (scopeMode == TaskListActivity.MODE_DONE) emptyList()
            else inScope(store.searchListItems(q, Folder.PLANNED))
            val done = if (includesDone) inScope(store.searchListItems(q, Folder.DONE)) else emptyList()
            planned + done
        } else if (tag != null) plannedAll else emptyList()

        val tasks = if (tag != null) found.filter { f -> f.tags.any { it.equals(tag, true) } } else found

        val chipTags = when {
            q.isNotEmpty() -> found.flatMap { it.tags }
            scoped -> plannedAll.flatMap { it.tags }
            else -> store.allTags()
        }.distinctBy { it.lowercase() }.take(MAX_TAG_CHIPS)

        val lists = if (scoped || q.isEmpty()) emptyList() else {
            val counts = plannedAll.groupingBy { it.listId }.eachCount()
            val byList = tasks.filter { !it.listId.isNullOrBlank() }.groupBy { it.listId }
            listStore.getLists().mapNotNull { l ->
                val hit = byList[l.id].orEmpty().map { it.title }
                if (l.name.contains(bare, true) || hit.isNotEmpty()) ListHit(l, hit.take(2), counts[l.id] ?: 0) else null
            }
        }

        val files = if (q.isEmpty()) emptyList() else {
            val ids = if (scoped) plannedAll.map { it.id }.toHashSet() else null
            (store.all(Folder.PLANNED) + store.all(Folder.DONE)).flatMap { t ->
                if (ids != null && t.id !in ids) emptyList()
                else t.attachments.filter { it.name.contains(q, true) }
                    .map { FileHit(it.name, it.sizeBytes, t.id, t.title) }
            }
        }

        val tagPool = if (scoped) plannedAll else store.plannedListItems()
        val tags = if (q.isEmpty()) emptyList() else {
            tagPool.flatMap { it.tags }.groupingBy { it.lowercase() }.eachCount()
                .filter { it.key.contains(bare, true) }
                .map { TagHit(it.key, it.value) }
                .sortedByDescending { it.count }
        }
        return Results(tasks, lists, files, tags, chipTags)
    }

    // ==================== ОТРИСОВКА ====================

    private fun render() {
        content.removeAllViews()
        val q = query
        val tagSelected = tagFilter != null
        content.addView(buildTagFilter())

        if (q.isEmpty() && !tagSelected) {
            content.addView(emptyState("Введите запрос для поиска"))
            return
        }
        var shown = 0
        fun section(title: String, count: Int, body: () -> Unit) {
            if (count == 0) return
            content.addView(sectionHeader(title, count))
            body()
            shown++
        }
        if (tab == Tab.ALL || tab == Tab.TASKS) section("Найдено в задачах", results.tasks.size) {
            results.tasks.forEach { content.addView(taskCard(it, q), cardLp()) }
        }
        if (tab == Tab.ALL || tab == Tab.LISTS) section("Списки", results.lists.size) {
            results.lists.forEach { content.addView(listCard(it, q), cardLp()) }
        }
        if (tab == Tab.TAGS) section("Теги", results.tags.size) {
            results.tags.forEach { content.addView(tagRow(it, q), cardLp()) }
        }
        if (tab == Tab.ALL || tab == Tab.FILES) section("Файлы", results.files.size) {
            results.files.forEach { content.addView(fileCard(it, q), cardLp()) }
        }
        if (shown == 0) {
            content.addView(emptyState(
                if (scoped && scopeTitle.isNotEmpty()) "В «$scopeTitle» ничего не найдено" else "Ничего не найдено"
            ))
        }
    }

    private fun cardLp() = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) }

    private fun emptyState(text: String): View = label(text, 15f, Pal.DIM).apply {
        gravity = Gravity.CENTER
        setPadding(0, dp(48), 0, dp(24))
    }

    private fun buildTagFilter(): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (results.chipTags.isEmpty() && tagFilter == null) return wrap
        wrap.addView(label("Фильтр по тегам", 13f, Pal.DIM).apply {
            setPadding(dp(4), dp(6), 0, dp(8))
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val tags = (listOfNotNull(tagFilter) + results.chipTags).distinctBy { it.lowercase() }
        tags.forEach { t ->
            val active = t.equals(tagFilter, true)
            row.addView(label("#$t", 14f, if (active) Pal.SEG_ACTIVE_TEXT else Pal.SEG_TEXT).apply {
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = if (active) roundStrokeBg(Pal.TASK_CHIP_BG, Pal.BLUE_BTN, 1.5f, 18)
                else roundBg(Pal.TASK_CARD, 18)
                setOnClickListener {
                    tagFilter = if (active) null else t
                    refresh(debounce = false)
                }
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
        }
        wrap.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        })
        return wrap
    }

    private fun sectionHeader(title: String, count: Int): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(18), dp(2), dp(10))
        addView(label(title, 19f, Pal.TEXT, bold = true), LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(label(count.toString(), 13f, Pal.TASK_CHIP_TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            minWidth = dp(30)
            setPadding(dp(10), dp(3), dp(10), dp(3))
            background = roundBg(Pal.TASK_CHIP_BG, 12)
        })
    }

    private fun pill(text: String, bg: Int, fg: Int): TextView = label(text, 12f, fg).apply {
        setPadding(dp(10), dp(4), dp(10), dp(4))
        background = roundBg(bg, 12)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun taskCard(item: TaskListItem, q: String): View {
        val done = item.completed != null
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundBg(Pal.TASK_CARD, 18)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            alpha = if (done) 0.75f else 1f
            setOnClickListener {
                startActivity(Intent(this@SearchActivity, TaskActivity::class.java).putExtra("id", item.id))
            }
        }
        val check = FrameLayout(this).apply {
            background = if (done) circleBg(Pal.GREEN_FILL) else ringCircleBg(Pal.BLUE_BTN, 2f)
            if (done) addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_check_bold)
                setColorFilter(Pal.BG)
                setPadding(dp(5), dp(5), dp(5), dp(5))
            })
            setOnClickListener { toggleDone(item) }
        }
        card.addView(check, LinearLayout.LayoutParams(dp(26), dp(26)).apply { topMargin = dp(1) })

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(label(highlightMatches(item.title, q), 17f, if (done) Pal.DONE else Pal.TEXT, bold = true).apply {
            if (done) strike(true)
        })
        val chips = FlowRow(this, 6, 6)
        val ctx = contextText(item)
        if (done) {
            val day = Fmt.dueWord(item.completed!!.toLocalDate()).replaceFirstChar { it.uppercase() }
            chips.addView(pill("Завершено · $day", Pal.GREEN_TINT_BG, Pal.GREEN_FILL))
        } else if (ctx.isNotEmpty()) {
            chips.addView(pill(ctx, Pal.TASK_CHIP_BG, Pal.TASK_CHIP_TEXT))
        }
        if (scoped && !done) dueText(item)?.let { chips.addView(pill(it, Pal.TAG_BG, Pal.TAG_TEXT)) }
        item.tags.take(3).forEach { chips.addView(pill("#$it", Pal.TAG_BG, Pal.TAG_TEXT)) }
        if (chips.childCount > 0) {
            body.addView(chips, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
        }
        card.addView(body, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(12) })

        if (scoped && !done) {
            card.addView(icon(R.drawable.ic_flag, if (item.starred) Pal.ORANGE else Pal.DIM, box = 36, pad = 8) {
                toggleStar(item)
            })
        }
        return card
    }

    /** Контекст результата: список и фрагмент совпадения («Шаг: …», «Заметка: …»). */
    private fun contextText(item: TaskListItem): String {
        val listName = if (scoped) null else {
            item.listId?.let { listStore.findList(it)?.name } ?: "Входящие"
        }
        val snippet = item.matchSnippet?.takeIf { it.isNotBlank() }
        return listOfNotNull(listName, snippet).joinToString(" · ")
    }

    private fun dueText(item: TaskListItem): String? {
        val r = item.remindAt
        val d = item.due
        return when {
            r != null -> Fmt.reminder(r)
            d != null -> Fmt.dueWord(d).replaceFirstChar { it.uppercase() }
            else -> null
        }
    }

    private fun listCard(hit: ListHit, q: String): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(Pal.TASK_CARD, 18)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setOnClickListener {
                startActivity(
                    Intent(this@SearchActivity, TaskListActivity::class.java)
                        .putExtra(TaskListActivity.EXTRA_MODE, TaskListActivity.MODE_CUSTOM)
                        .putExtra(TaskListActivity.EXTRA_LIST_ID, hit.list.id)
                        .putExtra(TaskListActivity.EXTRA_TITLE, hit.list.name)
                )
            }
        }
        card.addView(ListIcon.create(this, hit.list, 48, 22f))
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(label(highlightMatches(hit.list.name, q), 17f, Pal.TEXT, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        if (hit.matches.isNotEmpty()) {
            body.addView(label(highlightMatches(hit.matches.joinToString(" · "), q), 14f, Pal.DIM).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
        } else {
            body.addView(label(Fmt.pluralTasks(hit.count), 14f, Pal.DIM))
        }
        card.addView(body, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(12); marginEnd = dp(8) })
        card.addView(label(hit.count.toString(), 14f, Pal.BADGE_DARK_TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            minWidth = dp(34)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = roundBg(Pal.BADGE_LIGHT, 14)
        })
        return card
    }

    private fun tagRow(hit: TagHit, q: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = roundBg(Pal.TASK_CARD, 18)
        setPadding(dp(16), dp(14), dp(14), dp(14))
        addView(label(highlightMatches("#${hit.tag}", q), 17f, Pal.TEXT, bold = true),
            LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(label(Fmt.pluralTasks(hit.count), 14f, Pal.DIM))
        setOnClickListener {
            tagFilter = hit.tag
            input.text.clear()
            tab = Tab.TASKS
            styleTabs()
            refresh(debounce = false)
        }
    }

    private fun fileCard(hit: FileHit, q: String): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(Pal.TASK_CARD, 18)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setOnClickListener {
                startActivity(Intent(this@SearchActivity, TaskActivity::class.java).putExtra("id", hit.taskId))
            }
        }
        card.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_nav_files)
            setColorFilter(Pal.LINK_BLUE)
            setPadding(dp(11), dp(11), dp(11), dp(11))
            background = circleBg(Pal.TASK_CHIP_BG)
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(label(highlightMatches(hit.name, q), 16f, Pal.TEXT, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        body.addView(label("${Fmt.fileSize(hit.sizeBytes)} · ${hit.taskTitle}", 13f, Pal.DIM).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        card.addView(body, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(12) })
        return card
    }

    // ==================== ДЕЙСТВИЯ ====================

    private fun toggleDone(item: TaskListItem) {
        uiScope.launch {
            withContext(Dispatchers.IO) {
                if (item.completed != null) store.restore(item.id) else store.complete(item.id)
            }
            refresh(debounce = false)
        }
    }

    private fun toggleStar(item: TaskListItem) {
        uiScope.launch {
            withContext(Dispatchers.IO) { store.toggleStar(item.id) }
            refresh(debounce = false)
        }
    }
}
