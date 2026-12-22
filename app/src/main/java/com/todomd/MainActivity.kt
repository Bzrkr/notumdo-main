package com.todomd

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Главный экран NotumDo:
 * - Сегментированная панель папок («Все», «Работа», «Дом», «Хобби») с кнопкой настройки
 * - Умные карточки 2×4 («Сегодня», «Запланировано», «Входящие», «Все», «Срочные», «Важное», «Медкарта», «Завершено»)
 * - Пользовательские списки («Мои списки») с превью задач и счётчиками
 * - Сворачиваемая секция «Теги»
 * - Плавающая нижняя панель навигации («Главная», «Календарь», «Файлы», «Настройки») и FAB «+»
 */
class MainActivity : Activity() {

    private data class SmartCardViews(
        val card: LinearLayout,
        val badge: TextView,
        val dayNumber: TextView? = null
    )

    private data class FileFilterChipViews(
        val folder: Folder,
        val view: TextView,
        val bg: GradientDrawable
    )

    private data class MarkdownFileEntry(
        val file: File,
        val taskId: String,
        val previewTitle: String,
        val sizeBytes: Long,
        val lastModified: Long
    )

    companion object {
        const val ACTION_NEW_TASK = "com.todomd.ACTION_NEW_TASK"
        const val ACTION_NEW_TODAY_TASK = "com.todomd.ACTION_NEW_TODAY_TASK"
        private val RU_LOCALE: Locale = Locale.forLanguageTag("ru")
        private val FULL_DATE_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", RU_LOCALE)
        private val FULL_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy", RU_LOCALE)
        private val COLOR_CHIP_TEXT: Int = Color.parseColor("#E4E5EC")
        private val COLOR_FILE_ICON_BG: Int = Color.parseColor("#243054")
        private const val TAGS_COLLAPSED_LIMIT = 14
        const val EXTRA_TAB = "bottom_tab_name"
    }

    private lateinit var store: Store
    private lateinit var listStore: ListStore

    private lateinit var normalHeaderRow: LinearLayout
    private lateinit var headerTitleView: TextView

    private lateinit var homeScroll: ScrollView
    private lateinit var folderChipsRow: LinearLayout
    private lateinit var folderScrollView: HorizontalScrollView
    private lateinit var homeGrid: LinearLayout
    private val smartCards = mutableMapOf<String, SmartCardViews>()
    private val customSlotCards = mutableMapOf<String, SmartCardViews>()
    private lateinit var tagsFlow: FlowRow
    private lateinit var tagsChevron: ImageView
    private var tagsExpanded: Boolean = true
    private var showAllTags: Boolean = false
    private var lastTags: List<String> = emptyList()
    private lateinit var customListsContainer: LinearLayout
    private var lastPlannedItems: List<TaskListItem> = emptyList()
    private var hasLoadedHome: Boolean = false

    private lateinit var calendarContainer: LinearLayout
    private lateinit var calendarPanel: CalendarPanel
    private var restoredCalendarDate: LocalDate? = null

    private lateinit var filesContainer: LinearLayout
    private lateinit var filesFilterRow: LinearLayout
    private val fileFilterChips = mutableListOf<FileFilterChipViews>()
    private lateinit var filesRecyclerView: RecyclerView
    private lateinit var filesEmptyView: TextView
    private lateinit var filesAdapter: MarkdownFileAdapter
    private var selectedFileFolder: Folder = Folder.PLANNED

    private lateinit var profileContainer: ScrollView
    private lateinit var profileContent: LinearLayout
    private lateinit var profileActiveStat: TextView
    private lateinit var profileDoneStat: TextView
    private lateinit var profileListsStat: TextView

    private lateinit var fabBtn: FrameLayout
    private lateinit var bottomNavBar: LinearLayout
    private lateinit var navBar: BottomNavBar

    private var currentTab: BottomTab = BottomTab.HOME
    private var selectedFolder: String = ListStore.FOLDER_ALL
    private var navBottomInset: Int = 0

    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var reloadJob: Job? = null
    private var previewJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store.get(this)
        listStore = ListStore.get(this)
        setupSystemBars()
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN)

        savedInstanceState?.let { b ->
            currentTab = BottomTab.values().getOrElse(b.getInt("bottom_tab", 0)) { BottomTab.HOME }
            selectedFolder = b.getString("selected_folder") ?: ListStore.FOLDER_ALL
            tagsExpanded = b.getBoolean("tags_expanded", true)
            b.getString("cal_date")?.let {
                restoredCalendarDate = runCatching { LocalDate.parse(it) }.getOrNull()
            }
        }

        val rootFrame = FrameLayout(this).apply {
            setBackgroundColor(Pal.BG)
            fitsSystemWindows = true
        }

        val mainCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Pal.BG)
        }

        mainCol.addView(buildTopHeader(), LinearLayout.LayoutParams(MATCH, WRAP))

        val bodyFrame = FrameLayout(this)
        homeScroll = buildHomeTab()
        calendarContainer = buildCalendarTab()
        filesContainer = buildFilesTab()
        profileContainer = buildProfileTab()

        bodyFrame.addView(homeScroll, FrameLayout.LayoutParams(MATCH, MATCH))
        bodyFrame.addView(calendarContainer, FrameLayout.LayoutParams(MATCH, MATCH))
        bodyFrame.addView(filesContainer, FrameLayout.LayoutParams(MATCH, MATCH))
        bodyFrame.addView(profileContainer, FrameLayout.LayoutParams(MATCH, MATCH))

        mainCol.addView(bodyFrame, LinearLayout.LayoutParams(MATCH, 0, 1f))
        rootFrame.addView(mainCol, FrameLayout.LayoutParams(MATCH, MATCH))

        // Floating Action Button (+)
        fabBtn = buildFab()
        rootFrame.addView(
            fabBtn,
            FrameLayout.LayoutParams(dp(56), dp(56)).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                rightMargin = dp(20)
                bottomMargin = dp(90)
            }
        )

        // Floating Translucent Bottom Navigation Pill
        navBar = BottomNavBar(this) { selectBottomTab(it) }
        bottomNavBar = navBar.view
        rootFrame.addView(
            bottomNavBar,
            FrameLayout.LayoutParams(MATCH, dp(64)).apply {
                gravity = Gravity.BOTTOM
                leftMargin = dp(16)
                rightMargin = dp(16)
                bottomMargin = dp(14)
            }
        )

        ViewCompat.setOnApplyWindowInsetsListener(rootFrame) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            mainCol.setPadding(sysBars.left, sysBars.top, sysBars.right, 0)
            navBottomInset = sysBars.bottom
            updateFloatingMargins()
            insets
        }

        setContentView(rootFrame)
        selectBottomTab(currentTab, reloadNow = false)

        if (savedInstanceState == null) {
            handleShortcutIntent(intent)
        }
    }

    private fun updateFloatingMargins() {
        (bottomNavBar.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            lp.bottomMargin = dp(14) + navBottomInset
            bottomNavBar.layoutParams = lp
        }
        (fabBtn.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            lp.bottomMargin = dp(90) + navBottomInset
            fabBtn.layoutParams = lp
        }
        homeScroll.getChildAt(0)?.setPadding(0, dp(4), 0, dp(128) + navBottomInset)
        calendarPanel.setBottomInset(navBottomInset)
        filesRecyclerView.setPadding(dp(16), 0, dp(16), dp(128) + navBottomInset)
        profileContent.setPadding(dp(16), dp(8), dp(16), dp(128) + navBottomInset)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShortcutIntent(intent)
    }

    private fun handleShortcutIntent(intent: Intent?) {
        intent?.getStringExtra(EXTRA_TAB)?.let { name ->
            intent.removeExtra(EXTRA_TAB)
            BottomTab.values().firstOrNull { it.name == name }?.let { selectBottomTab(it) }
        }
        when (intent?.action) {
            ACTION_NEW_TASK -> {
                intent.action = null
                startActivity(Intent(this, TaskActivity::class.java))
            }
            ACTION_NEW_TODAY_TASK -> {
                intent.action = null
                startActivity(Intent(this, TaskActivity::class.java).putExtra("today", true))
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("bottom_tab", currentTab.ordinal)
        outState.putString("selected_folder", selectedFolder)
        outState.putBoolean("tags_expanded", tagsExpanded)
        outState.putString("cal_date", calendarPanel.selectedDate.toString())
    }

    override fun onResume() {
        super.onResume()
        reloadCurrentTab()
    }

    override fun onDestroy() {
        super.onDestroy()
        uiScope.cancel()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (currentTab != BottomTab.HOME) {
            selectBottomTab(BottomTab.HOME)
            return
        }
        super.onBackPressed()
    }

    // ==================== TOP HEADER & INLINE SEARCH ====================

    private fun buildTopHeader(): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Pal.BG)
        }

        normalHeaderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(12), dp(8), dp(6))
        }
        headerTitleView = label(getString(R.string.app_name), 26f, Pal.TEXT, bold = true).apply {
            letterSpacing = -0.02f
        }
        normalHeaderRow.addView(headerTitleView, LinearLayout.LayoutParams(0, WRAP, 1f))
        normalHeaderRow.addView(icon(R.drawable.ic_search, Pal.TEXT, box = 44, pad = 10) {
            openSearch()
        })
        normalHeaderRow.addView(icon(R.drawable.ic_more, Pal.TEXT, box = 44, pad = 10) { v ->
            showMainMenu(v)
        })

        wrap.addView(normalHeaderRow)
        return wrap
    }

    private fun openSearch(query: String = "") {
        startActivity(Intent(this, SearchActivity::class.java).putExtra(SearchActivity.EXTRA_QUERY, query))
    }

    // ==================== TAB 0: HOME DASHBOARD (SavedDo) ====================

    private fun buildHomeTab(): ScrollView {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(128))
        }

        // Сегментированная панель папок: [📁 Все | Работа | Дом | Хобби …] + кнопка настройки
        val segBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(Pal.SEG_BG, 26)
            setPadding(dp(4), dp(4), dp(5), dp(4))
        }
        folderChipsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val folderScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            // Мягкое затухание у правого края: видно, что вкладки прокручиваются
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(28))
            addView(folderChipsRow)
        }
        folderScrollView = folderScroll
        segBar.addView(folderScroll, LinearLayout.LayoutParams(0, WRAP, 1f))
        val tuneBtn = FrameLayout(this).apply {
            background = circleBg(Pal.CHIP_BG)
            foreground = ripple()
            isClickable = true
            isFocusable = true
            setOnClickListener { startActivity(Intent(this@MainActivity, FoldersActivity::class.java)) }
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_tune)
                setColorFilter(Pal.DIM)
            }, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        }
        segBar.addView(tuneBtn, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(4) })
        content.addView(segBar, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            leftMargin = dp(16); rightMargin = dp(16); bottomMargin = dp(12)
        })

        // Сетка умных карточек (до 8 штук, состав и порядок — экран «Списки»)
        homeGrid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
        }
        for (def in HomeSmart.ALL) {
            smartCards[def.key] = createSmartCard(
                def.title, def.iconRes, def.accent, def.badgeText,
                showDayNumber = def.key == HomeSmart.TODAY
            ) { openSmart(def.key) }
        }
        smartCards[HomeSmart.DONE]?.badge?.visibility = View.GONE
        content.addView(homeGrid, LinearLayout.LayoutParams(MATCH, WRAP))
        renderHomeGrid()

        // Заголовок «Мои списки» + «+ Список»
        val listsHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(18), dp(12), dp(8))
        }
        listsHeader.addView(sectionTitle("Мои списки"), LinearLayout.LayoutParams(0, WRAP, 1f))
        listsHeader.addView(label("+ Список", 13.5f, Pal.LINK_BLUE).apply {
            typeface = Pal.FONT_MEDIUM
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = ripple()
            setOnClickListener {
                showCreateListDialog()
            }
        })
        content.addView(listsHeader, LinearLayout.LayoutParams(MATCH, WRAP))

        customListsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
        }
        content.addView(customListsContainer, LinearLayout.LayoutParams(MATCH, WRAP))

        // Секция «Теги» (сворачиваемая)
        val tagsHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(10), dp(12), dp(8))
            isClickable = true
            setOnClickListener {
                tagsExpanded = !tagsExpanded
                applyTagsExpanded()
            }
        }
        tagsHeader.addView(sectionTitle("Теги"), LinearLayout.LayoutParams(0, WRAP, 1f))
        tagsChevron = ImageView(this).apply {
            setImageResource(R.drawable.ic_chevron_down)
            setColorFilter(Pal.LINK_BLUE)
        }
        tagsHeader.addView(tagsChevron, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(6) })
        content.addView(tagsHeader, LinearLayout.LayoutParams(MATCH, WRAP))

        tagsFlow = FlowRow(this, hGapDp = 8, vGapDp = 8).apply {
            background = roundBg(Pal.SEG_BG, 22)
            setPadding(dp(9), dp(9), dp(9), dp(9))
        }
        content.addView(tagsFlow, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            leftMargin = dp(16); rightMargin = dp(16)
        })
        applyTagsExpanded()

        return ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(content, FrameLayout.LayoutParams(MATCH, WRAP))
        }
    }

    private fun openSmart(key: String) {
        when (key) {
            HomeSmart.TODAY -> openTaskList(TaskListActivity.MODE_TODAY, null, "Сегодня")
            HomeSmart.SCHEDULED -> openTaskList(TaskListActivity.MODE_SCHEDULED, null, "Запланировано")
            HomeSmart.INBOX -> openTaskList(TaskListActivity.MODE_INBOX, null, "Входящие")
            HomeSmart.ALL_TASKS -> openTaskList(TaskListActivity.MODE_ALL, null, "Все")
            HomeSmart.URGENT -> openTaskList(TaskListActivity.MODE_URGENT, null, "Срочные")
            HomeSmart.STARRED -> openTaskList(TaskListActivity.MODE_STARRED, null, "Важное")
            HomeSmart.MED -> startActivity(Intent(this, MedicalActivity::class.java))
            HomeSmart.DONE -> openTaskList(TaskListActivity.MODE_DONE, null, "Завершено")
        }
    }

    /** Перестраивает сетку карточек по сохранённым слотам (включённые, максимум 8, по 2 в ряд). */
    private fun renderHomeGrid() {
        val slots = listStore.getHomeSlots().filter { it.enabled }.take(ListStore.MAX_HOME_SLOTS)
        for (v in smartCards.values + customSlotCards.values) {
            (v.card.parent as? ViewGroup)?.removeView(v.card)
        }
        customSlotCards.clear()
        homeGrid.removeAllViews()

        val cards = slots.mapNotNull { slot ->
            if (slot.isCustom) {
                val list = listStore.findList(slot.listId) ?: return@mapNotNull null
                createSmartCard(
                    list.name, 0, list.badgeColor(), Pal.TEXT, emoji = list.icon
                ) { openTaskList(TaskListActivity.MODE_CUSTOM, list.id, list.name) }
                    .also { customSlotCards[list.id] = it }
            } else {
                smartCards[slot.key]
            }
        }
        val rows = cards.chunked(2)
        rows.forEachIndexed { i, pair ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(pair[0].card, LinearLayout.LayoutParams(0, dp(64), 1f).apply { marginEnd = dp(4) })
            if (pair.size > 1) {
                row.addView(pair[1].card, LinearLayout.LayoutParams(0, dp(64), 1f).apply { marginStart = dp(4) })
            } else {
                row.addView(View(this), LinearLayout.LayoutParams(0, dp(64), 1f).apply { marginStart = dp(4) })
            }
            homeGrid.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply {
                if (i < rows.lastIndex) bottomMargin = dp(8)
            })
        }
    }

    private fun sectionTitle(text: String): TextView =
        label(text, 17f, Pal.TEXT, bold = true).apply { letterSpacing = -0.01f }

    private fun createSmartCard(
        title: String,
        iconRes: Int,
        accentColor: Int,
        badgeTextColor: Int,
        showDayNumber: Boolean = false,
        emoji: String? = null,
        onClick: () -> Unit
    ): SmartCardViews {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(Pal.CARD, 12)
            foreground = ripple()
            isClickable = true
            isFocusable = true
            setPadding(dp(10), dp(8), dp(8), dp(7))
            setOnClickListener { onClick() }
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val iconBox = FrameLayout(this)
        if (emoji != null) {
            iconBox.addView(TextView(this).apply {
                text = emoji
                textSize = 15f
                gravity = Gravity.CENTER
                includeFontPadding = false
            }, FrameLayout.LayoutParams(MATCH, MATCH))
        } else {
            iconBox.addView(ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(accentColor)
            }, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        val dayTv: TextView? = if (showDayNumber) {
            TextView(this).apply {
                textSize = 9f
                setTextColor(accentColor)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                includeFontPadding = false
                setPadding(0, dp(6), 0, 0)
                text = LocalDate.now().dayOfMonth.toString()
            }.also { iconBox.addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) }
        } else null
        val badge = TextView(this).apply {
            text = "0"
            textSize = 13f
            setTextColor(badgeTextColor)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minWidth = dp(36)
            includeFontPadding = false
            background = roundBg(accentColor, 100) // полностью скруглённая «таблетка»
            setPadding(dp(9), 0, dp(9), 0)
        }
        topRow.addView(iconBox, LinearLayout.LayoutParams(dp(23), dp(23)))
        topRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        topRow.addView(badge, LinearLayout.LayoutParams(WRAP, dp(22)))

        val titleTv = label(title, 15f, Pal.TEXT, bold = true).apply {
            maxLines = 1
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }

        card.addView(topRow, LinearLayout.LayoutParams(MATCH, WRAP))
        card.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        card.addView(titleTv, LinearLayout.LayoutParams(MATCH, WRAP))

        return SmartCardViews(card, badge, dayTv)
    }

    private fun formatBadgeCount(count: Int): String = if (count > 999) "999+" else count.toString()

    private fun renderFoldersAndDots() {
        val folders = listOf(ListStore.FOLDER_ALL) + listStore.getFolders()
        if (selectedFolder !in folders) selectedFolder = ListStore.FOLDER_ALL

        folderChipsRow.removeAllViews()
        folders.forEachIndexed { index, name ->
            val selected = name == selectedFolder
            val chip = FolderTabs.chip(this, name, selected, listStore.getFolderColor(name)).apply {
                isClickable = true
                setOnClickListener {
                    if (selectedFolder != name) {
                        selectedFolder = name
                        renderFoldersAndDots()
                        if (hasLoadedHome) renderCustomLists(lastPlannedItems) else reloadHomeData()
                    }
                }
            }
            folderChipsRow.addView(chip, LinearLayout.LayoutParams(WRAP, dp(40)).apply {
                if (index < folders.lastIndex) marginEnd = dp(4)
            })
            // Выбранная вкладка всегда в зоне видимости, а не за краем
            if (selected) chip.post {
                val target = (chip.left - (folderScrollView.width - chip.width) / 2).coerceAtLeast(0)
                folderScrollView.smoothScrollTo(target, 0)
            }
        }
    }

    private fun reloadHomeData() {
        reloadJob?.cancel()
        renderFoldersAndDots()
        renderHomeGrid()
        reloadJob = uiScope.launch {
            val (counts, allPlanned) = store.homeSnapshot()
            val tags = store.allTags()
            lastPlannedItems = allPlanned
            hasLoadedHome = true

            val today = LocalDate.now()
            var todayCount = 0
            var urgentCount = 0
            for (item in allPlanned) {
                val due = item.due
                if (due != null) {
                    if (due == today) todayCount++
                }
                if (item.remindAt != null) urgentCount++
            }

            fun setBadge(key: String, value: Int) {
                smartCards[key]?.badge?.text = formatBadgeCount(value)
            }
            setBadge(HomeSmart.TODAY, todayCount)
            smartCards[HomeSmart.TODAY]?.dayNumber?.text = today.dayOfMonth.toString()
            setBadge(HomeSmart.SCHEDULED, counts.scheduled)
            setBadge(HomeSmart.INBOX, counts.inbox)
            setBadge(HomeSmart.ALL_TASKS, counts.planned)
            setBadge(HomeSmart.URGENT, urgentCount)
            setBadge(HomeSmart.STARRED, counts.starred)
            setBadge(HomeSmart.MED, MedStore.count(this@MainActivity))
            val byList = allPlanned.groupingBy { it.listId }.eachCount()
            for ((listId, views) in customSlotCards) {
                views.badge.text = formatBadgeCount(byList[listId] ?: 0)
            }

            renderCustomLists(allPlanned)
            renderTags(tags)
        }
    }

    private fun applyTagsExpanded() {
        tagsFlow.visibility = if (tagsExpanded) View.VISIBLE else View.GONE
        tagsChevron.rotation = if (tagsExpanded) 0f else -90f
    }

    private fun renderTags(tags: List<String>) {
        lastTags = tags
        tagsFlow.removeAllViews()
        val limit = if (showAllTags) tags.size else minOf(tags.size, TAGS_COLLAPSED_LIMIT)
        val canExpand = tags.size > TAGS_COLLAPSED_LIMIT
        tagsFlow.addView(buildTagChip("Все теги", selected = true) {
            if (canExpand) {
                showAllTags = !showAllTags
                renderTags(lastTags)
            } else {
                openSearch("#")
            }
        })
        if (tags.isEmpty()) {
            tagsFlow.addView(label("Добавьте #тег в задачу", 13f, Pal.DIM).apply {
                setPadding(dp(6), dp(6), dp(6), dp(6))
            })
            return
        }
        for (i in 0 until limit) {
            val tag = tags[i]
            tagsFlow.addView(buildTagChip("#$tag", selected = false) { openSearch("#$tag") })
        }
    }

    private fun buildTagChip(text: String, selected: Boolean, onClick: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 14f
            setTextColor(if (selected) Pal.SEG_ACTIVE_TEXT else Pal.TAG_TEXT)
            typeface = if (selected) Pal.FONT_MEDIUM_BOLD else Pal.FONT_MEDIUM
            isSingleLine = true
            gravity = Gravity.CENTER
            background = roundBg(if (selected) Pal.SEG_ACTIVE_BG else Pal.TAG_BG, 100) // «таблетка»
            setPadding(dp(13), dp(7), dp(13), dp(7))
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun renderCustomLists(allPlanned: List<TaskListItem>) {
        val promoted = listStore.getHomeSlots().filter { it.isCustom }.map { it.listId }.toSet()
        val lists = listStore.getLists().let { all ->
            val visible = all.filter { it.id !in promoted }
            if (selectedFolder == ListStore.FOLDER_ALL) visible
            else listStore.folderListIds(selectedFolder).toSet().let { ids -> visible.filter { it.id in ids } }
        }

        val tasksByList = allPlanned.groupBy { it.listId }
        val today = LocalDate.now()
        customListsContainer.removeAllViews()

        if (lists.isEmpty()) {
            val emptyCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = roundBg(Pal.CARD, 16)
                setPadding(dp(20), dp(22), dp(20), dp(22))
            }
            emptyCard.addView(label("В папке «$selectedFolder» пока нет списков", 14.5f, Pal.DIM))
            val addBtn = label("+ Создать список", 14.5f, Pal.LINK_BLUE, bold = true).apply {
                setPadding(dp(14), dp(12), dp(14), dp(4))
                setOnClickListener {
                    showCreateListDialog()
                }
            }
            emptyCard.addView(addBtn)
            customListsContainer.addView(emptyCard, LinearLayout.LayoutParams(MATCH, WRAP))
        } else {
            for (customList in lists) {
                val items = tasksByList[customList.id].orEmpty()
                customListsContainer.addView(
                    buildCustomListCard(customList, items, today),
                    LinearLayout.LayoutParams(MATCH, WRAP).apply {
                        bottomMargin = dp(8)
                    }
                )
            }
        }
    }

    private fun buildCustomListCard(customList: CustomList, tasks: List<TaskListItem>, today: LocalDate): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(Pal.CARD, 16)
            foreground = ripple()
            isClickable = true
            isFocusable = true
            setPadding(dp(10), dp(10), dp(14), dp(10))
            setOnClickListener {
                openTaskList(TaskListActivity.MODE_CUSTOM, customList.id, customList.name)
            }
            setOnLongClickListener {
                showCustomListOptions(customList)
                true
            }
        }

        // Круглая цветная иконка слева
        card.addView(ListIcon.create(this, customList))

        // Название и подзаголовок-превью задач
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(10), 0)
        }
        val titleTv = label(customList.name, 15.5f, Pal.TEXT, bold = true).apply {
            maxLines = 1
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        val subtitleTv = label(buildListSubtitle(tasks, today), 13.5f, Pal.DIM).apply {
            maxLines = 1
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        }
        textCol.addView(titleTv)
        textCol.addView(subtitleTv)
        card.addView(textCol, LinearLayout.LayoutParams(0, WRAP, 1f))

        // Светлый бейдж счётчика справа
        val badge = TextView(this).apply {
            text = formatBadgeCount(tasks.size)
            textSize = 13f
            setTextColor(Pal.BADGE_DARK_TEXT)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minWidth = dp(36)
            includeFontPadding = false
            background = roundBg(Pal.BADGE_LIGHT, 100) // полностью скруглённая «таблетка»
            setPadding(dp(9), 0, dp(9), 0)
        }
        card.addView(badge, LinearLayout.LayoutParams(WRAP, dp(22)))

        return card
    }

    private fun buildListSubtitle(tasks: List<TaskListItem>, today: LocalDate): String {
        if (tasks.isEmpty()) return "Нет активных задач"
        val first = tasks.first()
        val rem = first.remindAt
        if (rem != null) {
            val prefix = when (rem.toLocalDate()) {
                today -> "Сегодня "
                today.plusDays(1) -> "Завтра "
                else -> ""
            }
            return "${first.title} · $prefix${FULL_DATE_TIME_FMT.format(rem)}"
        }
        if (tasks.size == 1) {
            val due = first.due
            return if (due != null) {
                val prefix = when (due) {
                    today -> "Сегодня "
                    today.plusDays(1) -> "Завтра "
                    else -> ""
                }
                "${first.title} · $prefix${FULL_DATE_FMT.format(due)}"
            } else {
                first.title
            }
        }
        return tasks.take(2).joinToString(" · ") { it.title }
    }

    private fun showCustomListOptions(customList: CustomList) {
        PaperModal.actions(
            ctx = this,
            title = "${customList.icon} ${customList.name}",
            items = listOf("Открыть список", "Переименовать", "Удалить список")
        ) { which ->
            when (which) {
                0 -> openTaskList(TaskListActivity.MODE_CUSTOM, customList.id, customList.name)
                1 -> PaperModal.input(
                    ctx = this,
                    title = "Переименовать список",
                    hint = "Название списка",
                    initialValue = customList.name
                ) { newName ->
                    val clean = newName.trim()
                    if (clean.isNotEmpty()) {
                        listStore.updateList(customList.copy(name = clean))
                        reloadHomeData()
                    }
                }
                2 -> PaperModal.confirm(
                    ctx = this,
                    title = "Удалить список «${customList.name}»?",
                    message = "Задачи из списка останутся и перенесутся во «Входящие».",
                    confirmText = "Удалить"
                ) {
                    uiScope.launch {
                        store.clearListAssignment(customList.id)
                        listStore.deleteList(customList.id)
                        reloadHomeData()
                    }
                }
            }
        }
    }

    // ==================== TAB 1: CALENDAR ====================

    private fun buildCalendarTab(): LinearLayout {
        calendarPanel = CalendarPanel(this, store, listStore, uiScope)
        restoredCalendarDate?.let { calendarPanel.restoreDate(it) }
        return calendarPanel.root.apply { visibility = View.GONE }
    }

    private fun reloadCalendarData() = calendarPanel.reload()

    // ==================== TAB 2: MARKDOWN FILES ====================

    private fun buildFilesTab(): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }

        filesFilterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(8), dp(16), dp(12))
        }
        val filterTabs = listOf(
            Folder.PLANNED to "Активные",
            Folder.DONE to "Завершённые",
            Folder.TRASH to "Корзина"
        )
        fileFilterChips.clear()
        filterTabs.forEach { (folder, title) ->
            val bg = roundBg(Pal.CHIP_BG, 20)
            val chip = TextView(this).apply {
                text = title
                textSize = 14f
                setTextColor(COLOR_CHIP_TEXT)
                background = bg
                setPadding(dp(16), dp(8), dp(16), dp(8))
                setOnClickListener {
                    if (selectedFileFolder != folder) {
                        selectedFileFolder = folder
                        reloadFilesData()
                    }
                }
            }
            fileFilterChips += FileFilterChipViews(folder, chip, bg)
            filesFilterRow.addView(chip, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
        }
        root.addView(filesFilterRow, LinearLayout.LayoutParams(MATCH, WRAP))

        filesAdapter = MarkdownFileAdapter { entry -> showMarkdownPreview(entry) }
        filesRecyclerView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = filesAdapter
            setPadding(dp(16), 0, dp(16), dp(128))
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        filesEmptyView = label("В этой папке пока нет .md файлов", 15f, Pal.DIM).apply {
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(48), dp(20), dp(20))
            visibility = View.GONE
        }

        val listFrame = FrameLayout(this).apply {
            addView(filesRecyclerView, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(filesEmptyView, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        }
        root.addView(listFrame, LinearLayout.LayoutParams(MATCH, 0, 1f))
        return root
    }

    private fun updateFileFilterChips() {
        fileFilterChips.forEach { chip ->
            val selected = chip.folder == selectedFileFolder
            chip.view.setTextColor(if (selected) Pal.TEXT else COLOR_CHIP_TEXT)
            chip.view.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            chip.bg.setColor(if (selected) Pal.BLUE else Pal.CHIP_BG)
        }
    }

    private fun reloadFilesData() {
        reloadJob?.cancel()
        updateFileFilterChips()
        val folder = selectedFileFolder

        reloadJob = uiScope.launch {
            val entries = withContext(Dispatchers.IO) {
                store.listMarkdownFiles(folder).map { file ->
                    val title = readMarkdownTitle(file)
                    MarkdownFileEntry(
                        file = file,
                        taskId = file.name.removeSuffix(".md"),
                        previewTitle = title,
                        sizeBytes = file.length(),
                        lastModified = file.lastModified()
                    )
                }
            }
            filesEmptyView.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
            filesAdapter.submit(entries)
        }
    }

    private fun readMarkdownTitle(file: File): String {
        val found = runCatching {
            file.bufferedReader().use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    if (line.startsWith("# ")) {
                        return@use line
                            .removePrefix("# ")
                            .removePrefix("~~")
                            .removeSuffix("~~")
                            .trim()
                    }
                    line = reader.readLine()
                }
                null
            }
        }.getOrNull()
        return found.orEmpty().ifBlank { file.name }
    }

    private fun showMarkdownPreview(entry: MarkdownFileEntry) {
        previewJob?.cancel()
        previewJob = uiScope.launch {
            val raw = withContext(Dispatchers.IO) {
                runCatching { entry.file.readText() }.getOrElse { "Не удалось прочитать файл" }
            }
            if (isFinishing || isDestroyed) return@launch
            val tv = label(raw, 12.5f, Pal.TEXT, mono = true).apply {
                setPadding(dp(18), dp(8), dp(18), dp(16))
                setLineSpacing(0f, 1.25f)
            }
            val scroll = ScrollView(this@MainActivity).apply { addView(tv) }
            PaperModal.custom(
                ctx = this@MainActivity,
                title = entry.previewTitle,
                contentView = scroll,
                positiveText = if (selectedFileFolder != Folder.TRASH) "Открыть задачу" else "Закрыть",
                cancelText = "Закрыть"
            ) {
                if (selectedFileFolder != Folder.TRASH) {
                    startActivity(Intent(this@MainActivity, TaskActivity::class.java).putExtra("id", entry.taskId))
                }
            }
        }
    }

    private inner class MarkdownFileAdapter(
        private val onClick: (MarkdownFileEntry) -> Unit
    ) : RecyclerView.Adapter<MarkdownFileAdapter.FileVH>() {

        private var items: List<MarkdownFileEntry> = emptyList()

        fun submit(newItems: List<MarkdownFileEntry>) {
            val old = items
            val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize(): Int = old.size
                override fun getNewListSize(): Int = newItems.size
                override fun areItemsTheSame(o: Int, n: Int): Boolean = old[o].taskId == newItems[n].taskId
                override fun areContentsTheSame(o: Int, n: Int): Boolean = old[o] == newItems[n]
            })
            items = newItems
            diff.dispatchUpdatesTo(this)
        }

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FileVH {
            val ctx = parent.context
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ctx.roundStrokeBg(Pal.CARD, Pal.CARD_STROKE, 1f, 18)
                foreground = ctx.ripple()
                isClickable = true
                setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(16), ctx.dp(14))
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply {
                    bottomMargin = ctx.dp(10)
                }
            }

            val iconWrap = FrameLayout(ctx).apply {
                background = ctx.circleBg(COLOR_FILE_ICON_BG)
            }
            val iv = ImageView(ctx).apply {
                setImageResource(R.drawable.ic_nav_files)
                setColorFilter(Pal.BLUE)
                setPadding(ctx.dp(10), ctx.dp(10), ctx.dp(10), ctx.dp(10))
            }
            iconWrap.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
            card.addView(iconWrap, LinearLayout.LayoutParams(ctx.dp(42), ctx.dp(42)))

            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ctx.dp(14), 0, ctx.dp(8), 0)
            }
            val titleTv = ctx.label("", 15.5f, Pal.TEXT, bold = true).apply {
                maxLines = 1
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }
            val metaTv = ctx.label("", 12f, Pal.DIM, mono = true).apply {
                maxLines = 1
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, ctx.dp(3), 0, 0)
            }
            col.addView(titleTv)
            col.addView(metaTv)
            card.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            return FileVH(card, titleTv, metaTv)
        }

        override fun onBindViewHolder(holder: FileVH, position: Int) {
            holder.bind(items[position])
        }

        inner class FileVH(
            root: View,
            private val titleTv: TextView,
            private val metaTv: TextView
        ) : RecyclerView.ViewHolder(root) {
            private var current: MarkdownFileEntry? = null

            init {
                root.setOnClickListener { current?.let(onClick) }
            }

            fun bind(entry: MarkdownFileEntry) {
                current = entry
                titleTv.text = entry.previewTitle
                metaTv.text = "${entry.file.name} · ${entry.sizeBytes} B"
            }
        }
    }

    // ==================== TAB 3: PROFILE & SETTINGS ====================

    private fun buildProfileTab(): ScrollView {
        profileContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(128))
        }

        // Карточка профиля (статична — собираем один раз)
        val headerCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundStrokeBg(Pal.CARD, Pal.CARD_STROKE, 1f, 20)
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        val avatar = FrameLayout(this).apply {
            background = circleBg(Pal.BLUE)
        }
        avatar.addView(
            label("ND", 18f, Pal.TEXT, bold = true).apply { gravity = Gravity.CENTER },
            FrameLayout.LayoutParams(MATCH, MATCH)
        )
        headerCard.addView(avatar, LinearLayout.LayoutParams(dp(52), dp(52)))

        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }
        infoCol.addView(label(getString(R.string.app_name), 19f, Pal.TEXT, bold = true))
        infoCol.addView(label("Локальный Markdown + AES-256 бэкап", 13f, Pal.DIM).apply {
            setPadding(0, dp(3), 0, 0)
        })
        headerCard.addView(infoCol, LinearLayout.LayoutParams(0, WRAP, 1f))
        profileContent.addView(headerCard, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            bottomMargin = dp(14)
        })

        // Мини-статистика (обновляем только TextView значений)
        val statsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val (activeTile, activeVal) = buildStatTile("В работе", "0", Pal.BLUE)
        val (doneTile, doneVal) = buildStatTile("Выполнено", "0", Pal.GREEN)
        val (listsTile, listsVal) = buildStatTile("Списков", "0", Pal.ORANGE)
        profileActiveStat = activeVal
        profileDoneStat = doneVal
        profileListsStat = listsVal
        statsRow.addView(activeTile, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(8) })
        statsRow.addView(doneTile, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(8) })
        statsRow.addView(listsTile, LinearLayout.LayoutParams(0, WRAP, 1f))
        profileContent.addView(statsRow, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            bottomMargin = dp(18)
        })

        profileContent.addView(
            label("УПРАВЛЕНИЕ", 12.5f, Pal.DIM, bold = true).apply {
                letterSpacing = 0.05f
                setPadding(dp(4), dp(4), dp(4), dp(10))
            }
        )

        profileContent.addView(buildProfileActionCard(R.drawable.ic_cloud, Pal.BLUE, "Синхронизация и бэкап", "Google Drive и шифрование AES-256") {
            startActivity(Intent(this, SyncActivity::class.java))
        })
        profileContent.addView(buildProfileActionCard(R.drawable.ic_delete, Pal.PINK, "Корзина", "Восстановление удалённых задач") {
            startActivity(Intent(this, TrashActivity::class.java))
        })
        profileContent.addView(buildProfileActionCard(R.drawable.ic_add, Pal.GREEN, "Создать список", "Добавить новый список в «МОИ СПИСКИ»") {
            showCreateListDialog()
        })
        profileContent.addView(buildProfileActionCard(R.drawable.ic_tag, Pal.ORANGE, "Добавить папку", "Новая категория для группировки списков") {
            showCreateFolderDialog()
        })

        return ScrollView(this).apply {
            visibility = View.GONE
            isVerticalScrollBarEnabled = false
            addView(profileContent, FrameLayout.LayoutParams(MATCH, WRAP))
        }
    }

    private fun reloadProfileData() {
        reloadJob?.cancel()
        reloadJob = uiScope.launch {
            val counts = store.homeCounts()
            val listsCount = listStore.getLists().size
            val foldersCount = listStore.getFolders().size

            profileActiveStat.text = counts.planned.toString()
            profileDoneStat.text = counts.done.toString()
            profileListsStat.text = "$listsCount · $foldersCount п."
        }
    }

    private fun buildStatTile(title: String, value: String, accent: Int): Pair<View, TextView> {
        val valueTv = label(value, 18f, accent, bold = true)
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundStrokeBg(Pal.CARD, Pal.CARD_STROKE, 1f, 18)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            addView(valueTv)
            addView(label(title, 12.5f, Pal.DIM).apply { setPadding(0, dp(4), 0, 0) })
        }
        return tile to valueTv
    }

    private fun buildProfileActionCard(
        iconRes: Int,
        tint: Int,
        title: String,
        subtitle: String,
        onClick: () -> Unit
    ): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundStrokeBg(Pal.CARD, Pal.CARD_STROKE, 1f, 18)
            foreground = ripple()
            isClickable = true
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { onClick() }
        }
        val iv = ImageView(this).apply {
            setImageResource(iconRes)
            setColorFilter(tint)
            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }
        col.addView(label(title, 16f, Pal.TEXT, bold = true))
        col.addView(label(subtitle, 13f, Pal.DIM).apply { setPadding(0, dp(2), 0, 0) })
        card.addView(iv)
        card.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
        return card.apply {
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply {
                bottomMargin = dp(10)
            }
        }
    }

    // ==================== FLOATING FAB & BOTTOM NAV ====================

    private fun buildFab(): FrameLayout {
        val fab = FrameLayout(this).apply {
            background = circleBg(Pal.BLUE)
            elevation = dp(8).toFloat()
            isClickable = true
            isFocusable = true
            // Нажатие — экран «Новая задача» (как «+» в списках), долгое — быстрое добавление
            setOnClickListener {
                val intent = Intent(this@MainActivity, TaskActivity::class.java)
                if (currentTab == BottomTab.CALENDAR) intent.putExtra("due", calendarPanel.selectedDate.toString())
                startActivity(intent)
            }
            setOnLongClickListener {
                showQuickAddDialog(if (currentTab == BottomTab.CALENDAR) calendarPanel.selectedDate else null)
                true
            }
        }
        val plus = ImageView(this).apply {
            setImageResource(R.drawable.ic_add)
            setColorFilter(Pal.TEXT)
        }
        fab.addView(plus, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
        return fab
    }

    private fun selectBottomTab(tab: BottomTab, reloadNow: Boolean = true) {
        currentTab = tab
        headerTitleView.text = when (tab) {
            BottomTab.HOME -> getString(R.string.app_name)
            BottomTab.CALENDAR -> "Календарь"
            BottomTab.FILES -> "Файлы"
            BottomTab.PROFILE -> "Настройки"
        }

        homeScroll.visibility = if (tab == BottomTab.HOME) View.VISIBLE else View.GONE
        calendarContainer.visibility = if (tab == BottomTab.CALENDAR) View.VISIBLE else View.GONE
        filesContainer.visibility = if (tab == BottomTab.FILES) View.VISIBLE else View.GONE
        profileContainer.visibility = if (tab == BottomTab.PROFILE) View.VISIBLE else View.GONE

        navBar.select(tab)

        if (reloadNow) reloadCurrentTab()
    }

    private fun reloadCurrentTab() {
        when (currentTab) {
            BottomTab.HOME -> reloadHomeData()
            BottomTab.CALENDAR -> reloadCalendarData()
            BottomTab.FILES -> reloadFilesData()
            BottomTab.PROFILE -> reloadProfileData()
        }
    }

    // ==================== DIALOGS & NAVIGATION ====================

    private fun openTaskList(mode: String, listId: String?, title: String) {
        startActivity(
            Intent(this, TaskListActivity::class.java).apply {
                putExtra(TaskListActivity.EXTRA_MODE, mode)
                if (listId != null) putExtra(TaskListActivity.EXTRA_LIST_ID, listId)
                putExtra(TaskListActivity.EXTRA_TITLE, title)
            }
        )
    }

    private fun showMainMenu(anchor: View) {
        showPaperMenu(
            anchor,
            listOf(
                PaperMenuItem("Редактировать списки", R.drawable.ic_edit, isDividerAfter = true) {
                    startActivity(Intent(this, ListsSettingsActivity::class.java))
                },
                PaperMenuItem("Корзина", R.drawable.ic_trash_line) {
                    startActivity(Intent(this, TrashActivity::class.java))
                }
            ),
            large = true
        )
    }

    private fun showQuickAddDialog(presetDate: LocalDate? = null) {
        val lists = listStore.getLists()
        var chosenListId: String? = null
        var chosenDue: LocalDate? = presetDate

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(14))
        }

        val titleEdit = EditText(this).apply {
            hint = "Что нужно сделать?"
            setTextColor(Pal.TEXT)
            setHintTextColor(Pal.SYNTAX)
            textSize = 16f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = roundStrokeBg(Pal.BG, Pal.DIVIDER, 1f, 12)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        body.addView(titleEdit, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            bottomMargin = dp(12)
        })

        // Выбор списка (горизонтальные чипы)
        body.addView(label("Список", 12.5f, Pal.DIM).apply { setPadding(0, 0, 0, dp(6)) })
        val listRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun rebuildListChips() {
            listRow.removeAllViews()
            val options: List<Pair<String?, String>> = listOf(null to "Входящие") + lists.map { it.id to "${it.icon} ${it.name}" }
            options.forEach { (id, labelTxt) ->
                val active = chosenListId == id
                val chip = label(labelTxt, 13f, if (active) Pal.TEXT else Pal.DIM, bold = active).apply {
                    background = roundBg(if (active) Pal.BLUE else Pal.BG, 14)
                    setPadding(dp(12), dp(7), dp(12), dp(7))
                    setOnClickListener {
                        chosenListId = id
                        rebuildListChips()
                    }
                }
                listRow.addView(chip, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(6) })
            }
        }
        rebuildListChips()
        body.addView(
            HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(listRow)
            },
            LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(12) }
        )

        // Быстрый выбор срока
        val dateRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun rebuildDateChips() {
            dateRow.removeAllViews()
            val today = LocalDate.now()
            val opts = listOf(
                null to "Без срока",
                today to "Сегодня",
                today.plusDays(1) to "Завтра"
            )
            opts.forEach { (d, txt) ->
                val active = chosenDue == d
                val chip = label(txt, 13f, if (active) Pal.TEXT else Pal.DIM, bold = active).apply {
                    background = roundBg(if (active) Pal.BLUE else Pal.BG, 14)
                    setPadding(dp(12), dp(7), dp(12), dp(7))
                    setOnClickListener {
                        chosenDue = d
                        rebuildDateChips()
                    }
                }
                dateRow.addView(chip, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(6) })
            }
        }
        rebuildDateChips()
        body.addView(dateRow, LinearLayout.LayoutParams(MATCH, WRAP))

        PaperModal.custom(
            ctx = this,
            title = "Новая задача",
            contentView = body,
            positiveText = "Создать",
            cancelText = "Отмена",
            neutralText = "+ Список",
            onNeutral = { showCreateListDialog() }
        ) {
            val txt = titleEdit.text.toString().trim()
            if (txt.isEmpty()) return@custom
            uiScope.launch {
                withContext(Dispatchers.IO) {
                    store.create(txt, due = chosenDue, listId = chosenListId)
                }
                paperToast("Задача добавлена")
                reloadCurrentTab()
            }
        }
    }

    private fun showCreateListDialog() {
        ListEditor.show(this, ListEditor.newDraft()) { d ->
            listStore.addListWithColor(d.name, d.icon, d.color, d.folder)
            paperToast("Список «${d.name}» создан")
            reloadCurrentTab()
        }
    }

    private fun showCreateFolderDialog() {
        FolderEditor.show(this, null) { reloadCurrentTab() }
    }
}
