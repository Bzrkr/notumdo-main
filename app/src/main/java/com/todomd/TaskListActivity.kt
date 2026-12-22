package com.todomd

import android.app.Activity
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.todomd.data.TaskEntity
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Экран списка задач: «Запланировано», «Входящие», «Важное», «Завершено» и пользовательские списки.
 * Выполнен в тёмном карточном стиле с фильтрами по датам, группами, блоком «Выполнено сегодня»
 * и расширенной нижней панелью быстрого добавления.
 */
class TaskListActivity : Activity() {
    companion object {
        const val EXTRA_MODE = "list_mode"
        const val EXTRA_LIST_ID = "list_id"
        const val EXTRA_TITLE = "list_title"

        const val MODE_SCHEDULED = "SCHEDULED"
        const val MODE_INBOX = "INBOX"
        const val MODE_STARRED = "STARRED"
        const val MODE_DONE = "DONE"
        const val MODE_CUSTOM = "CUSTOM"
        const val MODE_TODAY = "TODAY"
        const val MODE_ALL = "ALL"
        const val MODE_URGENT = "URGENT"

        private const val PAGE_SIZE = 50
        private const val REQ_PICK_ATTACHMENT = 401
    }

    private enum class DateFilter { ALL, TODAY, TOMORROW, WEEK }

    private lateinit var store: Store
    private lateinit var listStore: ListStore
    private lateinit var adapter: TaskCardAdapter

    // Header
    private lateinit var headerNormalRow: LinearLayout
    private lateinit var headerTitleView: TextView
    private lateinit var headerSubtitleView: TextView

    // Filter pills & sort
    private lateinit var filterScroll: HorizontalScrollView
    private lateinit var filterRow: LinearLayout
    private val filterPillViews = mutableMapOf<DateFilter, TextView>()
    private lateinit var sortRow: LinearLayout
    private lateinit var sortLabel: TextView
    private lateinit var sortResetBtn: View

    // Body & undo
    private lateinit var emptyView: TextView
    private lateinit var undoBar: LinearLayout
    private lateinit var undoText: TextView

    // Quick-add bar
    private lateinit var barContainer: LinearLayout
    private lateinit var draftMetaScroll: HorizontalScrollView
    private lateinit var draftMetaRow: LinearLayout
    private lateinit var input: EditText
    private lateinit var draftFolderBtn: FrameLayout
    private lateinit var draftScheduleBtn: ImageView
    private lateinit var draftAttachBtn: ImageView

    private var listMode = MODE_INBOX
    private var customListId: String? = null
    private var screenTitle = "Входящие"
    private var dateFilter = DateFilter.ALL
    private var completedExpanded = false
    private val collapsedSections = mutableSetOf<String>()
    private var quickAddOpen = false
    private lateinit var fab: FrameLayout
    private var sort = 0
    private val sorts = arrayOf("дате выполнения", "дате завершения", "названию")

    // Quick-add draft properties
    private var draftListId: String? = null
    private var draftDue: LocalDate? = null
    private var draftRemindAt: LocalDateTime? = null
    private var draftStarred = false
    private var draftRepeat: Repeat? = null
    private val draftAttachments = mutableListOf<TaskAttachment>()

    // Data cache
    private var loadedCount = 0
    private var hasMore = true
    private var isLoading = false
    private var lastActiveItems: List<TaskListItem> = emptyList()
    private var lastDoneTodayItems: List<TaskListItem> = emptyList()
    private var listMap: Map<String, CustomList> = emptyMap()

    private var loadJob: Job? = null
    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var undoId: String? = null
    private val hideUndo = Runnable { undoBar.visibility = View.GONE }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupSystemBars(Pal.BG)
        store = Store.get(this)
        listStore = ListStore.get(this)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        listMode = savedInstanceState?.getString("list_mode")
            ?: intent.getStringExtra(EXTRA_MODE)
            ?: MODE_INBOX
        customListId = savedInstanceState?.getString("list_id")
            ?: intent.getStringExtra(EXTRA_LIST_ID)
        screenTitle = savedInstanceState?.getString("list_title")
            ?: intent.getStringExtra(EXTRA_TITLE)
            ?: defaultTitleFor(listMode)

        resetDraftDefaults()

        val isDoneMode = listMode == MODE_DONE
        adapter = TaskCardAdapter(
            ctx = this,
            onCheck = { item, wasCompleted ->
                if (wasCompleted || isDoneMode) restoreDone(item) else complete(item)
            },
            onOpen = { openTask(it) },
            onToggleCompleted = {
                completedExpanded = !completedExpanded
                renderCurrentList()
            },
            onEmptyChanged = { isEmpty ->
                emptyView.visibility = if (isEmpty) View.VISIBLE else View.GONE
            },
            onFlag = { item -> toggleImportant(item) },
            onToggleSection = { key ->
                if (!collapsedSections.remove(key)) collapsedSections.add(key)
                renderCurrentList()
            }
        )

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Pal.BG)
            fitsSystemWindows = true
        }

        // 1. Header
        root.addView(buildHeader(), LinearLayout.LayoutParams(MATCH, WRAP))

        // 2. Date filter pills (active lists, created once and updated in place)
        filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(10))
        }
        initFilterPills()
        filterScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            visibility = if (isDoneMode) View.GONE else View.VISIBLE
            addView(filterRow)
        }
        root.addView(filterScroll, LinearLayout.LayoutParams(MATCH, WRAP))

        // 3. Sort row (only for DONE mode)
        sortLabel = label("", 13f, Pal.DIM, mono = true).apply {
            setPadding(dp(16), dp(10), dp(8), dp(10))
            setOnClickListener { showSortMenu(it) }
        }
        sortRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(Pal.TASK_CARD, 14)
            visibility = if (isDoneMode) View.VISIBLE else View.GONE
        }
        sortResetBtn = icon(R.drawable.ic_close, Pal.DIM) {
            sort = 0
            reload()
        }.apply { visibility = View.GONE }
        sortRow.addView(sortLabel, LinearLayout.LayoutParams(0, WRAP, 1f))
        sortRow.addView(sortResetBtn)
        root.addView(sortRow, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            setMargins(dp(16), dp(4), dp(16), dp(10))
        })

        // 4. Task list RecyclerView
        val lm = LinearLayoutManager(this)
        val recycler = RecyclerView(this).apply {
            layoutManager = lm
            adapter = this@TaskListActivity.adapter
            clipToPadding = false
            setPadding(0, dp(2), 0, dp(96))
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    val total = lm.itemCount
                    val lastVisible = lm.findLastVisibleItemPosition()
                    if (listMode == MODE_DONE && !isLoading && hasMore && total > 0 && lastVisible >= total - 5) {
                        loadNextPage()
                    }
                }
            })
        }
        attachItemTouchHelper(recycler)

        emptyView = label(emptyText(), 15f, Pal.DIM).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.3f)
            setPadding(dp(32), dp(24), dp(32), dp(24))
            visibility = View.GONE
        }

        val frame = FrameLayout(this)
        frame.addView(recycler, FrameLayout.LayoutParams(MATCH, MATCH))
        frame.addView(emptyView, FrameLayout.LayoutParams(MATCH, MATCH))

        // Плавающая кнопка «+»: нажатие — экран «Новая задача», долгое нажатие — быстрое добавление
        fab = FrameLayout(this).apply {
            background = circleBg(Pal.BLUE_BTN)
            foreground = ripple()
            elevation = dp(6).toFloat()
            isClickable = true
            isFocusable = true
            setOnClickListener { openNewTask() }
            setOnLongClickListener { openQuickAdd(); true }
        }
        fab.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_add)
            setColorFilter(Pal.TEXT)
        }, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
        frame.addView(fab, FrameLayout.LayoutParams(dp(60), dp(60), Gravity.BOTTOM or Gravity.END).apply {
            setMargins(0, 0, dp(20), dp(20))
        })
        ViewCompat.setOnApplyWindowInsetsListener(fab) { v, insets ->
            val navBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            (v.layoutParams as FrameLayout.LayoutParams).bottomMargin = navBars.bottom + dp(20)
            v.requestLayout()
            insets
        }
        root.addView(frame, LinearLayout.LayoutParams(MATCH, 0, 1f))

        // 5. Undo bar
        undoText = label("Задача завершена", 14f, Pal.TEXT)
        undoBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(Pal.TASK_CARD, 14)
            setPadding(dp(16), 0, dp(4), 0)
            visibility = View.GONE
        }
        undoBar.addView(undoText, LinearLayout.LayoutParams(0, WRAP, 1f))
        val undoBtn = label("ВЕРНУТЬ", 13.5f, Pal.BLUE_BTN, true).apply {
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = ripple()
            setOnClickListener { undo() }
        }
        undoBar.addView(undoBtn)
        root.addView(undoBar, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            setMargins(dp(16), dp(4), dp(16), dp(6))
        })

        // 6. Redesigned Bottom Quick-Add Bar
        barContainer = buildQuickAddBar(isDoneMode)
        root.addView(barContainer, LinearLayout.LayoutParams(MATCH, WRAP))

        ViewCompat.setOnApplyWindowInsetsListener(barContainer) { v, insets ->
            val navBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            v.setPadding(dp(16), dp(8), dp(16), navBars.bottom + dp(14))
            insets
        }

        setContentView(root)

        savedInstanceState?.let { b ->
            sort = b.getInt("sort", 0)
            completedExpanded = b.getBoolean("completed_expanded", false)
            dateFilter = runCatching { DateFilter.valueOf(b.getString("date_filter", "ALL")) }
                .getOrDefault(DateFilter.ALL)
            if (b.containsKey("draft_list_id")) draftListId = b.getString("draft_list_id")
            if (b.containsKey("draft_due")) {
                draftDue = b.getString("draft_due")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            }
            if (b.containsKey("draft_remind")) {
                draftRemindAt = b.getString("draft_remind")?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
            }
            draftStarred = b.getBoolean("draft_starred", draftStarred)
            b.getString("draft_attachments")?.let { rawAtt ->
                draftAttachments.clear()
                draftAttachments.addAll(TaskEntity.parseAttachments(rawAtt))
            }
            undoId = b.getString("undo_id")
            if (b.getBoolean("undo_visible", false) && undoId != null) {
                undoText.text = b.getString("undo_text", "Задача завершена")
                undoBar.visibility = View.VISIBLE
                undoBar.postDelayed(hideUndo, 6000)
            }
        }
        updateDraftVisuals()
        updateChrome()
    }

    private fun buildHeader(): LinearLayout {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Pal.BG)
        }

        headerNormalRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(10), dp(10))
        }

        // Circular back button
        val backBtn = FrameLayout(this).apply {
            background = circleBg(Pal.TASK_CARD)
            isClickable = true
            isFocusable = true
            setOnClickListener { finish() }
        }
        backBtn.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_back)
                setColorFilter(Pal.TEXT)
            },
            FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
        )
        headerNormalRow.addView(backBtn, LinearLayout.LayoutParams(dp(40), dp(40)))

        // Category icon badge
        val iconBox = buildHeaderIconBadge()
        headerNormalRow.addView(iconBox, LinearLayout.LayoutParams(dp(42), dp(42)).apply {
            marginStart = dp(10)
        })

        // Title + subtitle stack
        val titleStack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        headerTitleView = TextView(this).apply {
            text = screenTitle
            textSize = 20f
            setTextColor(Pal.TEXT)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        headerSubtitleView = TextView(this).apply {
            text = scopeSubtitle(0)
            textSize = 13f
            setTextColor(Pal.DIM)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        titleStack.addView(headerTitleView)
        titleStack.addView(headerSubtitleView, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            topMargin = dp(1)
        })
        headerNormalRow.addView(titleStack, LinearLayout.LayoutParams(0, WRAP, 1f).apply {
            marginStart = dp(12)
            marginEnd = dp(4)
        })

        // Search & More icons
        val searchBtn = icon(R.drawable.ic_search, Pal.SEG_TEXT, box = 42, pad = 9) {
            openSearch()
        }
        val moreBtn = icon(R.drawable.ic_more, Pal.SEG_TEXT, box = 42, pad = 9) { v ->
            showMenu(v)
        }
        headerNormalRow.addView(searchBtn)
        if (listMode == MODE_DONE || listMode == MODE_CUSTOM) headerNormalRow.addView(moreBtn)

        wrap.addView(headerNormalRow, LinearLayout.LayoutParams(MATCH, WRAP))
        return wrap
    }

    private fun buildHeaderIconBadge(): FrameLayout {
        val box = FrameLayout(this)
        when (listMode) {
            MODE_SCHEDULED -> {
                box.background = roundBg(Pal.BLUE_ICON_BG, 13)
                box.addView(
                    ImageView(this).apply {
                        setImageResource(R.drawable.ic_calendar_tray)
                        setColorFilter(Color.parseColor("#5A8BFF"))
                    },
                    FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
                )
            }
            MODE_INBOX -> {
                box.background = roundBg(Color.parseColor("#3A291C"), 13)
                box.addView(
                    ImageView(this).apply {
                        setImageResource(R.drawable.ic_inbox)
                        setColorFilter(Pal.ORANGE)
                    },
                    FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
                )
            }
            MODE_STARRED -> {
                box.background = roundBg(Color.parseColor("#3E1D27"), 13)
                box.addView(
                    ImageView(this).apply {
                        setImageResource(R.drawable.ic_spark_star)
                        setColorFilter(Pal.PINK)
                    },
                    FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
                )
            }
            MODE_TODAY, MODE_ALL, MODE_URGENT -> {
                val (res, tint, bg) = when (listMode) {
                    MODE_TODAY -> Triple(R.drawable.ic_home_today, Pal.BLUE, Pal.BLUE_ICON_BG)
                    MODE_URGENT -> Triple(R.drawable.ic_alarm_clock, Pal.RED, Color.parseColor("#3E1D27"))
                    else -> Triple(R.drawable.ic_layers, Pal.SLATE, Pal.LIST_CHIP_BG)
                }
                box.background = roundBg(bg, 13)
                box.addView(
                    ImageView(this).apply {
                        setImageResource(res)
                        setColorFilter(tint)
                    },
                    FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
                )
            }
            MODE_DONE -> {
                box.background = roundBg(Pal.GREEN_TINT_BG, 13)
                box.addView(
                    ImageView(this).apply {
                        setImageResource(R.drawable.ic_check)
                        setColorFilter(Pal.GREEN_FILL)
                    },
                    FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
                )
            }
            else -> {
                val meta = listStore.findList(customListId)
                ListIcon.bind(box, meta?.icon ?: "📋", meta?.iconBgColor() ?: Pal.BLUE_ICON_BG, 19f)
            }
        }
        return box
    }

    private fun buildQuickAddBar(isDoneMode: Boolean): LinearLayout {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Pal.BG)
            setPadding(dp(16), dp(8), dp(16), dp(14))
            visibility = if (isDoneMode) View.GONE else View.VISIBLE
        }

        // Draft metadata chips row (shown when user picks due date, reminder, important, repeat or files)
        draftMetaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        draftMetaScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            addView(draftMetaRow)
        }
        container.addView(draftMetaScroll, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            bottomMargin = dp(8)
        })

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        // Left dark pill containing: [Folder Circle] [Input] [Schedule Icon] [Attach Icon]
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundStrokeBg(Pal.INPUT_PILL_BG, Pal.INPUT_PILL_STROKE, 1f, 27)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }

        draftFolderBtn = FrameLayout(this).apply {
            background = circleBg(Color.parseColor("#252834"))
            isClickable = true
            isFocusable = true
            setOnClickListener { pickDraftList() }
        }
        pill.addView(draftFolderBtn, LinearLayout.LayoutParams(dp(38), dp(38)))

        input = EditText(this).apply {
            hint = "Новая задача..."
            setTextColor(Pal.TEXT)
            setHintTextColor(Color.parseColor("#6E7385"))
            textSize = 15.5f
            background = null
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND
            setPadding(dp(12), dp(6), dp(6), dp(6))
            setOnFocusChangeListener { _, hasFocus ->
                if (!hasFocus && text.isNullOrBlank() && draftAttachments.isEmpty()) {
                    post { if (!input.hasFocus()) closeQuickAdd() }
                }
            }
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEND || action == EditorInfo.IME_ACTION_DONE) {
                    addTask()
                    true
                } else false
            }
        }
        pill.addView(input, LinearLayout.LayoutParams(0, WRAP, 1f))

        draftScheduleBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_calendar_tray)
            setColorFilter(Color.parseColor("#4F7BFF"))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = ripple()
            isClickable = true
            isFocusable = true
            setOnClickListener { openDraftOptions() }
        }
        pill.addView(draftScheduleBtn, LinearLayout.LayoutParams(dp(38), dp(38)))

        draftAttachBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_attach)
            setColorFilter(Color.parseColor("#8E94AA"))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = ripple()
            isClickable = true
            isFocusable = true
            setOnClickListener { launchAttachmentPicker() }
        }
        pill.addView(draftAttachBtn, LinearLayout.LayoutParams(dp(38), dp(38)))

        row.addView(pill, LinearLayout.LayoutParams(0, dp(54), 1f))

        // Right blue circular submit button ↑
        val sendBtn = FrameLayout(this).apply {
            background = circleBg(Pal.BLUE_BTN)
            isClickable = true
            isFocusable = true
            setOnClickListener { addTask() }
        }
        sendBtn.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_arrow_up)
                setColorFilter(Pal.TEXT)
            },
            FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
        )
        row.addView(sendBtn, LinearLayout.LayoutParams(dp(54), dp(54)).apply {
            marginStart = dp(10)
        })

        container.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        return container
    }

    private fun resetDraftDefaults() {
        draftListId = if (listMode == MODE_CUSTOM) customListId else null
        draftDue = if (listMode == MODE_SCHEDULED || listMode == MODE_TODAY) LocalDate.now() else null
        draftRemindAt = null
        draftStarred = listMode == MODE_STARRED
        draftRepeat = null
        draftAttachments.clear()
    }

    private fun updateDraftVisuals() {
        // Update left circular folder selector button
        draftFolderBtn.removeAllViews()
        val chosenList = listStore.findList(draftListId)
        if (chosenList != null) {
            ListIcon.bind(draftFolderBtn, chosenList.icon, chosenList.iconBgColor(), 17f)
        } else {
            draftFolderBtn.background = circleBg(Color.parseColor("#252834"))
            draftFolderBtn.addView(
                ImageView(this).apply {
                    setImageResource(R.drawable.ic_inbox)
                    setColorFilter(Color.parseColor("#DCE0EE"))
                },
                FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
            )
        }

        val hasOptions = draftDue != null || draftRemindAt != null || draftStarred || draftRepeat != null
        draftScheduleBtn.setColorFilter(if (hasOptions) Pal.BLUE_BTN else Color.parseColor("#5B82F5"))
        draftAttachBtn.setColorFilter(if (draftAttachments.isNotEmpty()) Pal.BLUE_BTN else Color.parseColor("#8E94AA"))

        // Populate draft metadata chips above input pill
        draftMetaRow.removeAllViews()

        val defaultDue = if (listMode == MODE_SCHEDULED || listMode == MODE_TODAY) LocalDate.now() else null
        val showDueChip = draftRemindAt != null || (draftDue != null && draftDue != defaultDue)
        if (showDueChip) {
            val txt = Fmt.dueChipLabel(draftDue, draftRemindAt)
            draftMetaRow.addView(
                makeDraftChip("🕒 $txt ×", Pal.TIME_CHIP_BG, Pal.TIME_CHIP_TEXT) {
                    draftDue = defaultDue
                    draftRemindAt = null
                    updateDraftVisuals()
                }
            )
        }
        val defaultStarred = listMode == MODE_STARRED
        if (draftStarred && !defaultStarred) {
            draftMetaRow.addView(
                makeDraftChip("★ Важно ×", Pal.IMPORTANT_BG, Pal.IMPORTANT_TEXT) {
                    draftStarred = false
                    updateDraftVisuals()
                }
            )
        }
        draftRepeat?.let { r ->
            draftMetaRow.addView(
                makeDraftChip("↻ ${Fmt.repeat(r)} ×", Pal.LIST_CHIP_BG, Color.parseColor("#C6CAD8")) {
                    draftRepeat = null
                    updateDraftVisuals()
                }
            )
        }
        draftAttachments.toList().forEach { att ->
            draftMetaRow.addView(
                makeDraftChip("📎 ${att.name.take(18)} ×", Pal.LIST_CHIP_BG, Color.parseColor("#C6CAD8")) {
                    draftAttachments.remove(att)
                    uiScope.launch(Dispatchers.IO) { store.deleteAttachmentFile(att.uri) }
                    updateDraftVisuals()
                }
            )
        }

        draftMetaScroll.visibility = if (draftMetaRow.childCount > 0) View.VISIBLE else View.GONE
    }

    private fun makeDraftChip(text: String, bg: Int, color: Int, onClick: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 12f
            setTextColor(color)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = roundBg(bg, 10)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(6) }
            setOnClickListener { onClick() }
        }

    private fun pickDraftList() {
        val lists = listStore.getLists()
        val labels = listOf("📥 Входящие") + lists.map { "${it.icon} ${it.name}" }
        PaperModal.actions(
            ctx = this,
            title = "Папка для задачи",
            items = labels
        ) { which ->
            draftListId = if (which == 0) null else lists[which - 1].id
            updateDraftVisuals()
        }
    }

    private fun openDraftOptions() {
        val starOption = if (draftStarred) "Убрать отметку «Важно»" else "Отметить «Важно»"
        val items = listOf(
            "Срок: Сегодня",
            "Срок: Завтра",
            "Выбрать дату…",
            "Время напоминания…",
            starOption,
            "Повтор…",
            "Сбросить параметры"
        )
        PaperModal.actions(
            ctx = this,
            title = "Параметры новой задачи",
            items = items
        ) { which ->
            when (which) {
                0 -> {
                    draftDue = LocalDate.now()
                    updateDraftVisuals()
                }
                1 -> {
                    draftDue = LocalDate.now().plusDays(1)
                    updateDraftVisuals()
                }
                2 -> {
                    PaperModal.pickDate(this, draftDue ?: LocalDate.now()) { d ->
                        draftDue = d
                        updateDraftVisuals()
                    }
                }
                3 -> {
                    val baseDate = draftRemindAt?.toLocalDate() ?: draftDue ?: LocalDate.now()
                    val baseTime = draftRemindAt?.toLocalTime() ?: LocalTime.now().plusHours(1).withMinute(0)
                    PaperModal.pickTime(this, baseTime) { t ->
                        draftDue = baseDate
                        draftRemindAt = LocalDateTime.of(baseDate, t)
                        updateDraftVisuals()
                    }
                }
                4 -> {
                    draftStarred = !draftStarred
                    updateDraftVisuals()
                }
                5 -> {
                    RepeatDialog.show(this, draftRepeat, draftDue ?: LocalDate.now()) { r ->
                        draftRepeat = r
                        if (r != null && draftDue == null) draftDue = LocalDate.now()
                        updateDraftVisuals()
                    }
                }
                6 -> {
                    draftDue = if (listMode == MODE_SCHEDULED || listMode == MODE_TODAY) LocalDate.now() else null
                    draftRemindAt = null
                    draftStarred = listMode == MODE_STARRED
                    draftRepeat = null
                    updateDraftVisuals()
                }
            }
        }
    }

    private fun launchAttachmentPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        runCatching {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_PICK_ATTACHMENT)
        }.onFailure {
            paperToast("Не удалось открыть выбор файла")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_ATTACHMENT && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            uiScope.launch {
                val att = withContext(Dispatchers.IO) { store.importAttachment(uri) }
                if (att != null) {
                    draftAttachments.add(att)
                    updateDraftVisuals()
                    paperToast("Прикреплено: ${att.name}")
                } else {
                    paperToast("Файл слишком большой (макс. 25 МБ) или недоступен")
                }
            }
        }
    }

    private fun openNewTask() {
        startActivity(Intent(this, TaskActivity::class.java).apply {
            if (listMode == MODE_SCHEDULED || listMode == MODE_TODAY) putExtra("today", true)
            if (listMode == MODE_STARRED) putExtra("starred", true)
            if (listMode == MODE_CUSTOM && customListId != null) putExtra("list_id", customListId)
        })
    }

    private fun openQuickAdd() {
        if (listMode == MODE_DONE) return
        quickAddOpen = true
        updateChrome()
        input.requestFocus()
        showKeyboard(input)
    }

    private fun closeQuickAdd(): Boolean {
        if (!quickAddOpen) return false
        quickAddOpen = false
        hideKeyboard(input)
        input.clearFocus()
        updateChrome()
        return true
    }

    private fun toggleImportant(t: TaskListItem) {
        uiScope.launch {
            withContext(Dispatchers.IO) { store.toggleStar(t.id) }
            reload()
        }
    }

    private fun openSearch() {
        startActivity(
            Intent(this, SearchActivity::class.java)
                .putExtra(EXTRA_MODE, listMode)
                .putExtra(EXTRA_LIST_ID, customListId)
                .putExtra(EXTRA_TITLE, screenTitle)
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("list_mode", listMode)
        outState.putString("list_id", customListId)
        outState.putString("list_title", screenTitle)
        outState.putInt("sort", sort)
        outState.putBoolean("completed_expanded", completedExpanded)
        outState.putString("date_filter", dateFilter.name)
        outState.putString("draft_list_id", draftListId)
        outState.putString("draft_due", draftDue?.toString())
        outState.putString("draft_remind", draftRemindAt?.toString())
        outState.putBoolean("draft_starred", draftStarred)
        outState.putString("draft_attachments", TaskEntity.formatAttachments(draftAttachments))
        outState.putString("undo_id", undoId)
        outState.putString("undo_text", undoText.text.toString())
        outState.putBoolean("undo_visible", undoBar.visibility == View.VISIBLE)
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::undoBar.isInitialized) undoBar.removeCallbacks(hideUndo)
        uiScope.cancel()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (closeQuickAdd()) return
        super.onBackPressed()
    }

    private fun defaultTitleFor(mode: String): String = when (mode) {
        MODE_SCHEDULED -> "Запланировано"
        MODE_INBOX -> "Входящие"
        MODE_STARRED -> "Важное"
        MODE_DONE -> "Завершено"
        MODE_TODAY -> "Сегодня"
        MODE_ALL -> "Все"
        MODE_URGENT -> "Срочные"
        else -> listStore.findList(customListId)?.name ?: "Список"
    }

    private fun scopeSubtitle(count: Int): String = Fmt.pluralTasks(count)

    private fun emptyText(): String = when (listMode) {
        MODE_SCHEDULED -> "Нет запланированных задач.\nДобавьте новую задачу ниже."
        MODE_INBOX -> "Входящие пусты.\nВремя чистого листа."
        MODE_STARRED -> "Нет важных задач.\nОтметьте задачу звёздочкой."
        MODE_DONE -> "Пока нет завершённых задач"
        MODE_TODAY -> "На сегодня задач нет.\nВремя чистого листа."
        MODE_ALL -> "Нет активных задач.\nДобавьте новую задачу ниже."
        MODE_URGENT -> "Нет задач со временем выполнения.\nУкажите время в сроке задачи."
        else -> "В списке «$screenTitle» пока нет задач"
    }

    private fun updateChrome() {
        val isDone = listMode == MODE_DONE
        if (::fab.isInitialized) {
            fab.visibility = if (isDone || quickAddOpen) View.GONE else View.VISIBLE
        }
        barContainer.visibility = if (isDone || !quickAddOpen) View.GONE else View.VISIBLE
        filterScroll.visibility = if (isDone) View.GONE else View.VISIBLE
        sortRow.visibility = if (isDone) View.VISIBLE else View.GONE
        emptyView.text = emptyText()
        sortLabel.text = "Сортировка по ${sorts[sort]} ▾"
        sortResetBtn.visibility = if (sort != 0) View.VISIBLE else View.GONE
    }

    private fun reload() {
        sortLabel.text = "Сортировка по ${sorts[sort]} ▾"
        sortResetBtn.visibility = if (sort != 0) View.VISIBLE else View.GONE
        loadJob?.cancel()
        loadedCount = 0
        hasMore = true
        isLoading = true
        loadJob = uiScope.launch {
            try {
                listMap = listStore.getListsById()
                val (all, doneTodayScoped) = withContext(Dispatchers.IO) {
                    val active = when (listMode) {
                        MODE_SCHEDULED -> store.scheduledListItems()
                        MODE_INBOX -> store.inboxListItems()
                        MODE_STARRED -> store.starredListItems()
                        MODE_DONE -> store.doneListItems(sort, PAGE_SIZE, 0)
                        MODE_CUSTOM -> {
                            val lid = customListId
                            if (lid != null) store.listItems(lid) else emptyList()
                        }
                        MODE_TODAY -> {
                            val today = LocalDate.now()
                            store.plannedListItems().filter { it.due == today }
                        }
                        MODE_URGENT -> store.plannedListItems().filter { it.remindAt != null }
                        else -> store.plannedListItems()
                    }
                    val doneTodayRaw = if (listMode != MODE_DONE) store.doneTodayListItems() else emptyList()
                    val scoped = when (listMode) {
                        MODE_SCHEDULED -> doneTodayRaw.filter { it.due != null }
                        MODE_INBOX -> doneTodayRaw.filter { it.due == null && it.listId.isNullOrBlank() }
                        MODE_STARRED -> doneTodayRaw.filter { it.starred }
                        MODE_CUSTOM -> doneTodayRaw.filter { it.listId == customListId }
                        MODE_TODAY -> doneTodayRaw.filter { it.due == LocalDate.now() }
                        MODE_ALL -> doneTodayRaw
                        MODE_URGENT -> doneTodayRaw.filter { it.remindAt != null }
                        else -> emptyList()
                    }
                    active to scoped
                }
                lastActiveItems = all
                lastDoneTodayItems = doneTodayScoped
                headerSubtitleView.text = scopeSubtitle(all.size)
                loadedCount = all.size
                hasMore = listMode == MODE_DONE && all.size == PAGE_SIZE
                rebuildFilterPills(all)
                renderCurrentList()
            } finally {
                if (loadJob === coroutineContext[Job]) {
                    isLoading = false
                }
            }
        }
    }

    private fun initFilterPills() {
        filterRow.removeAllViews()
        filterPillViews.clear()
        val order = listOf(DateFilter.ALL, DateFilter.TODAY, DateFilter.TOMORROW, DateFilter.WEEK)
        for (value in order) {
            val pill = TextView(this).apply {
                textSize = 14f
                setPadding(dp(14), dp(9), dp(14), dp(9))
                setOnClickListener {
                    if (dateFilter != value) {
                        dateFilter = value
                        rebuildFilterPills(lastActiveItems)
                        renderCurrentList()
                    }
                }
            }
            filterPillViews[value] = pill
            filterRow.addView(pill, LinearLayout.LayoutParams(WRAP, WRAP).apply {
                marginEnd = dp(8)
            })
        }
    }

    private fun rebuildFilterPills(items: List<TaskListItem>) {
        if (listMode == MODE_DONE) {
            filterScroll.visibility = View.GONE
            return
        }
        val today = LocalDate.now()
        val tomorrow = today.plusDays(1)
        val weekEnd = today.plusDays(7)
        var todayCount = 0
        var tomorrowCount = 0
        var weekCount = 0
        for (it in items) {
            val d = it.due ?: continue
            if (!d.isAfter(today)) todayCount++
            if (d == tomorrow) tomorrowCount++
            if (!d.isBefore(today) && !d.isAfter(weekEnd)) weekCount++
        }

        val shouldShow = listMode == MODE_SCHEDULED || todayCount > 0 || tomorrowCount > 0 || weekCount > 0
        filterScroll.visibility = if (shouldShow) View.VISIBLE else View.GONE
        if (!shouldShow) {
            dateFilter = DateFilter.ALL
            return
        }

        updateFilterPill(DateFilter.ALL, "Все · ${items.size}")
        updateFilterPill(DateFilter.TODAY, if (todayCount > 0) "Сегодня · $todayCount" else "Сегодня")
        updateFilterPill(DateFilter.TOMORROW, if (tomorrowCount > 0) "Завтра · $tomorrowCount" else "Завтра")
        updateFilterPill(DateFilter.WEEK, if (weekCount > 0) "На неделе · $weekCount" else "На неделе")
    }

    private fun updateFilterPill(value: DateFilter, text: String) {
        val pill = filterPillViews[value] ?: return
        val active = dateFilter == value
        pill.text = text
        pill.setTextColor(if (active) Pal.TEXT else Pal.SEG_TEXT)
        pill.typeface = if (active) Typeface.DEFAULT_BOLD else Pal.FONT_MEDIUM
        pill.background = roundBg(if (active) Pal.BLUE_BTN else Pal.TASK_CARD, 20)
    }

    private fun renderCurrentList() {
        val today = LocalDate.now()
        val tomorrow = today.plusDays(1)
        val weekEnd = today.plusDays(7)

        val filtered = if (listMode == MODE_DONE) {
            lastActiveItems
        } else {
            when (dateFilter) {
                DateFilter.ALL -> lastActiveItems
                DateFilter.TODAY -> lastActiveItems.filter { it.due != null && !it.due.isAfter(today) }
                DateFilter.TOMORROW -> lastActiveItems.filter { it.due == tomorrow }
                DateFilter.WEEK -> lastActiveItems.filter {
                    it.due != null && !it.due.isBefore(today) && !it.due.isAfter(weekEnd)
                }
            }
        }

        val rows = ArrayList<TaskCardAdapter.Row>(filtered.size + 8)
        if (listMode == MODE_DONE) {
            for (item in filtered) {
                rows.add(
                    TaskCardAdapter.Row.TaskCard(
                        item = item,
                        listMeta = item.listId?.let { listMap[it] },
                        isCompletedRow = true,
                        showDueChip = true
                    )
                )
            }
        } else {
            // «Выполнено сегодня (N)» — свернутая плашка над секциями
            if (lastDoneTodayItems.isNotEmpty()) {
                rows.add(TaskCardAdapter.Row.CompletedHeader(lastDoneTodayItems.size, completedExpanded))
                if (completedExpanded) {
                    for (doneItem in lastDoneTodayItems) {
                        rows.add(TaskCardAdapter.Row.TaskCard(
                            item = doneItem,
                            listMeta = doneItem.listId?.let { listMap[it] },
                            isCompletedRow = true
                        ))
                    }
                }
            }

            val hasDatedItems = filtered.any { it.due != null }
            if (hasDatedItems) {
                // Секции: «Просрочено», затем даты по возрастанию, в конце «Без срока»
                val overdue = filtered.filter { it.due != null && it.due.isBefore(today) }
                val byDate = sortedMapOf<LocalDate, MutableList<TaskListItem>>()
                val noDate = mutableListOf<TaskListItem>()
                for (item in filtered) {
                    val d = item.due
                    when {
                        d == null -> noDate.add(item)
                        d.isBefore(today) -> Unit
                        else -> byDate.getOrPut(d) { mutableListOf() }.add(item)
                    }
                }
                fun section(key: String, label: String, isOverdue: Boolean, items: List<TaskListItem>) {
                    if (items.isEmpty()) return
                    val collapsed = key in collapsedSections
                    rows.add(TaskCardAdapter.Row.DateHeader(label, isOverdue, key, collapsed))
                    if (collapsed) return
                    for (item in items) {
                        rows.add(TaskCardAdapter.Row.TaskCard(item = item, listMeta = item.listId?.let { listMap[it] }))
                    }
                }
                section("overdue", "Просрочено", true, overdue)
                for ((d, items) in byDate) section(d.toString(), Fmt.sectionTitle(d, today), false, items)
                section("none", Fmt.sectionTitle(null, today), false, noDate)
            } else {
                for (item in filtered) {
                    rows.add(TaskCardAdapter.Row.TaskCard(item = item, listMeta = item.listId?.let { listMap[it] }))
                }
            }
        }

        adapter.submit(rows, "")
    }

    private fun loadNextPage() {
        if (listMode != MODE_DONE || isLoading || !hasMore) return
        isLoading = true
        loadJob = uiScope.launch {
            try {
                val more = store.doneListItems(sort, PAGE_SIZE, loadedCount)
                val extraRows = more.map { item ->
                    TaskCardAdapter.Row.TaskCard(
                        item = item,
                        listMeta = item.listId?.let { listMap[it] },
                        isCompletedRow = true,
                        showDueChip = true
                    )
                }
                adapter.appendTaskCards(extraRows)
                loadedCount += more.size
                hasMore = more.size == PAGE_SIZE
            } finally {
                if (loadJob === coroutineContext[Job]) isLoading = false
            }
        }
    }

    private fun addTask() {
        val raw = input.text.toString().trim()
        if (raw.isEmpty()) return
        input.text.clear()
        val due = draftDue
        val remindAt = draftRemindAt
        val starred = draftStarred
        val repeat = draftRepeat
        val targetListId = draftListId
        val attachments = draftAttachments.toList()
        resetDraftDefaults()
        updateDraftVisuals()
        uiScope.launch {
            withContext(Dispatchers.IO) {
                store.create(
                    title = raw,
                    due = due,
                    starred = starred,
                    listId = targetListId,
                    remindAt = remindAt,
                    repeat = repeat,
                    attachments = attachments
                )
            }
            reload()
        }
    }

    private fun openTask(t: TaskListItem) {
        startActivity(Intent(this, TaskActivity::class.java).putExtra("id", t.id))
    }

    private fun complete(t: TaskListItem) {
        uiScope.launch {
            val done = withContext(Dispatchers.IO) { store.complete(t.id) }
            if (done != null) {
                undoId = done.id
                undoText.text = if (done.repeat != null) "Завершено · создан следующий повтор" else "Задача завершена"
                undoBar.visibility = View.VISIBLE
                undoBar.removeCallbacks(hideUndo)
                undoBar.postDelayed(hideUndo, 6000)
            }
            reload()
        }
    }

    private fun restoreDone(t: TaskListItem) {
        uiScope.launch {
            withContext(Dispatchers.IO) { store.restore(t.id) }
            paperToast("Возвращено в активные")
            reload()
        }
    }

    private fun undo() {
        val id = undoId ?: return
        undoId = null
        undoBar.removeCallbacks(hideUndo)
        undoBar.visibility = View.GONE
        uiScope.launch {
            withContext(Dispatchers.IO) { store.restore(id) }
            reload()
        }
    }

    private fun showSortMenu(anchor: View) {
        showPaperMenu(
            anchor,
            sorts.mapIndexed { i, s ->
                PaperMenuItem("По $s") {
                    sort = i
                    reload()
                }
            },
            alignRight = false
        )
    }

    private fun editCurrentList() {
        val list = listStore.findList(customListId) ?: return
        ListEditor.show(this, ListEditor.draftOf(list), title = "Настройки списка") { d ->
            val badgeHex = ListStore.hex(d.color)
            val colorChanged = !list.badgeColorHex.equals(badgeHex, true)
            listStore.updateList(list.copy(
                name = d.name,
                icon = d.icon,
                folder = d.folder,
                badgeColorHex = if (colorChanged) badgeHex else list.badgeColorHex,
                iconBgHex = if (colorChanged) ListStore.hex(ListStore.iconBgFor(d.color)) else list.iconBgHex
            ))
            screenTitle = d.name
            recreate()
        }
    }

    private fun showMenu(anchor: View) {
        val items = mutableListOf<PaperMenuItem>()
        if (listMode == MODE_DONE) {
            items += PaperMenuItem("Очистить завершённые", R.drawable.ic_delete, isDividerAfter = true) {
                PaperModal.confirm(
                    ctx = this,
                    title = "Очистить завершённые?",
                    message = "Все завершённые задачи будут перемещены в корзину."
                ) {
                    uiScope.launch {
                        withContext(Dispatchers.IO) { store.trashAllDone() }
                        reload()
                    }
                }
            }
        }
        if (listMode == MODE_CUSTOM && customListId != null) {
            items += PaperMenuItem("Редактировать списки", R.drawable.ic_edit, isDividerAfter = true) { editCurrentList() }
            items += PaperMenuItem("Удалить список", R.drawable.ic_delete, isDividerAfter = true) {
                val lid = customListId ?: return@PaperMenuItem
                PaperModal.confirm(
                    ctx = this,
                    title = "Удалить список «$screenTitle»?",
                    message = "Задачи из списка останутся и переместятся во «Входящие».",
                    confirmText = "Удалить"
                ) {
                    uiScope.launch {
                        store.clearListAssignment(lid)
                        listStore.deleteList(lid)
                        finish()
                    }
                }
            }
        }
        showPaperMenu(anchor, items)
    }

    private fun attachItemTouchHelper(rv: RecyclerView) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rect = RectF()
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Pal.TEXT
            textSize = dp(13).toFloat()
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val radius = dp(20).toFloat()

        val callback = object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN,
            ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
        ) {
            private var dragged = false

            override fun getMovementFlags(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder): Int {
                val pos = viewHolder.bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || listMode == MODE_DONE) return 0
                if (adapter.activeTaskAt(pos) == null) return 0
                val dragFlags = if ((listMode == MODE_INBOX || listMode == MODE_CUSTOM) && dateFilter == DateFilter.ALL) {
                    ItemTouchHelper.UP or ItemTouchHelper.DOWN
                } else 0
                return makeMovementFlags(dragFlags, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT)
            }

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val from = viewHolder.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
                if (!adapter.canDrag(from, to)) return false
                adapter.moveItem(from, to)
                dragged = true
                return true
            }

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                if (dragged) {
                    dragged = false
                    val ids = adapter.activeTaskIds()
                    uiScope.launch { store.updateSortOrder(ids) }
                }
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val pos = viewHolder.bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION) return
                val item = adapter.activeTaskAt(pos) ?: run {
                    adapter.notifyItemChanged(pos)
                    return
                }
                if (direction == ItemTouchHelper.RIGHT) {
                    adapter.removeAt(pos)
                    complete(item)
                } else {
                    PaperModal.actions(
                        ctx = this@TaskListActivity,
                        title = item.title,
                        items = listOf("Перенести на завтра", "Удалить в корзину"),
                        onCancel = { adapter.notifyItemChanged(pos) }
                    ) { which ->
                        uiScope.launch {
                            withContext(Dispatchers.IO) {
                                if (which == 0) store.postponeToTomorrow(item.id)
                                else store.trash(item.id)
                            }
                            paperToast(if (which == 0) "Перенесено на завтра" else "Перемещено в корзину")
                            reload()
                        }
                    }
                }
            }

            override fun onChildDraw(
                c: Canvas,
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                dX: Float,
                dY: Float,
                actionState: Int,
                isCurrentlyActive: Boolean
            ) {
                if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE && dX != 0f) {
                    val v = viewHolder.itemView
                    bgPaint.color = if (dX > 0) Pal.GREEN else Pal.PINK
                    val padH = dp(16).toFloat()
                    val padBottom = dp(12).toFloat()
                    rect.set(
                        v.left + padH,
                        v.top.toFloat(),
                        v.right - padH,
                        v.bottom - padBottom
                    )
                    val save = c.save()
                    c.clipRect(rect)
                    c.drawRoundRect(rect, radius, radius, bgPaint)
                    val textY = rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
                    if (dX > 0) {
                        c.drawText("Выполнить", rect.left + dp(20), textY, textPaint)
                    } else {
                        val label = "Завтра / Корзина"
                        val w = textPaint.measureText(label)
                        c.drawText(label, rect.right - w - dp(20), textY, textPaint)
                    }
                    c.restoreToCount(save)
                }
                super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
            }
        }
        ItemTouchHelper(callback).attachToRecyclerView(rv)
    }
}
