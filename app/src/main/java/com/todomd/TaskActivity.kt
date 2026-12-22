package com.todomd

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.todomd.data.TaskEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Экран задачи («Новая задача» / «Задача»): название, чипсы параметров (дата, время, повтор, список),
 * карточка подзадач и «Поток задачи» — лента сообщений, файлов, фото и голосовых.
 */
class TaskActivity : Activity() {
    companion object {
        private const val REQ_NOTIF_PERM = 101
        private const val REQ_STEP = 507
        private val WHITESPACE_REGEX = Regex("""\s{2,}""")
    }

    private lateinit var store: Store
    private lateinit var listStore: ListStore
    private lateinit var task: Task
    private var folder = Folder.PLANNED
    private var saved = false
    private var skipSave = false

    private lateinit var pathView: TextView
    private lateinit var searchEdit: EditText
    private lateinit var titleRing: FrameLayout
    private lateinit var titleGlyph: ImageView
    private lateinit var titleEdit: EditText
    private lateinit var noteView: TextView
    private lateinit var chipsRow: FlowRow
    private lateinit var stepsHeader: TextView
    private lateinit var stepsTrack: FrameLayout
    private lateinit var stepsFill: View
    private lateinit var stepsBox: LinearLayout
    private lateinit var newStepEdit: EditText
    private lateinit var scroll: ScrollView
    private lateinit var panel: StreamPanel
    private lateinit var attacher: StreamAttacher

    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val msgs = mutableListOf<StreamMsg>()
    private var stepStreams: Map<String, StepStream> = emptyMap()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupSystemBars(Pal.BG)
        store = Store.get(this)
        listStore = ListStore.get(this)

        val taskId = savedInstanceState?.getString("task_id") ?: intent.getStringExtra("id")
        val found = taskId?.let { store.find(it) }
        if (found != null) {
            task = found.first
            folder = found.second
            saved = true
        } else {
            task = Task(taskId ?: newId(), "")
            if (intent.getBooleanExtra("today", false)) task.due = LocalDate.now()
            intent.getStringExtra("due")?.let { d -> runCatching { LocalDate.parse(d) }.getOrNull()?.let { task.due = it } }
            if (intent.getBooleanExtra("starred", false)) task.starred = true
            intent.getStringExtra("list_id")?.takeIf { it.isNotBlank() }?.let { task.listId = it }
        }
        savedInstanceState?.let { restoreDraft(it, isNew = found == null) }

        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                (if (saved) 0 else WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        )

        // Поток: лента из файла + вложения задачи, которых в ленте еще нет (старые задачи).
        val data = TaskStreamStore.load(this, task.id)
        msgs.addAll(data.msgs)
        stepStreams = data.steps
        val known = msgs.mapTo(HashSet()) { it.path }
        val baseTime = task.created.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        task.attachments.filter { it.uri !in known }.forEachIndexed { i, a ->
            msgs.add(StreamMsg.fromAttachment(a, baseTime + i))
        }
        msgs.sortBy { it.time }

        panel = StreamPanel(
            act = this,
            scope = uiScope,
            msgs = msgs,
            onChanged = ::onStreamChanged,
            onDeleted = { m ->
                if (m.isAttachment) task.attachments.removeAll { it.uri == m.path }
                if (m.path.isNotEmpty()) store.deleteAttachmentFile(m.path)
            },
            onAttach = { hideKeyboard(titleEdit); attacher.open() },
            onScrollToEnd = ::scrollToEnd
        )
        attacher = StreamAttacher(this, uiScope, caption = { panel.takeCaption() }) { list ->
            list.forEach { panel.add(it) }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Pal.BG)
            fitsSystemWindows = true
        }
        root.addView(buildHeader(), LinearLayout.LayoutParams(MATCH, WRAP))

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(6), dp(16), dp(16))
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(content)
        }
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        content.addView(buildTitleRow(), LinearLayout.LayoutParams(MATCH, WRAP))
        noteView = label("", 15f, Pal.DIM).apply {
            setLineSpacing(0f, 1.25f)
            setPadding(dp(40), 0, 0, dp(4))
            setOnClickListener { editNote() }
        }
        content.addView(noteView, LinearLayout.LayoutParams(MATCH, WRAP))
        chipsRow = FlowRow(this, hGapDp = 8, vGapDp = 8)
        content.addView(chipsRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })
        content.addView(buildStepsCard(), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(18) })
        content.addView(streamDivider("ПОТОК ЗАДАЧИ"), LinearLayout.LayoutParams(MATCH, WRAP).apply {
            topMargin = dp(24); bottomMargin = dp(12)
        })
        content.addView(panel.feed, LinearLayout.LayoutParams(MATCH, WRAP))

        root.addView(panel.inputBar, LinearLayout.LayoutParams(MATCH, WRAP))
        setContentView(root)

        refreshAll()
        renderSteps()
        panel.render()
        if (!saved) titleEdit.requestFocus()
    }

    private fun restoreDraft(b: Bundle, isNew: Boolean) {
        b.getString("draft_title")?.let { task.title = it }
        b.getString("draft_note")?.let { task.note = it }
        saved = b.getBoolean("saved", saved)
        if (!isNew) return
        b.getString("draft_due")?.let { task.due = runCatching { LocalDate.parse(it) }.getOrNull() }
        b.getString("draft_remind")?.let { task.remindAt = runCatching { LocalDateTime.parse(it) }.getOrNull() }
        val stepsText = b.getStringArrayList("steps_text")
        val stepsDone = b.getBooleanArray("steps_done")
        if (stepsText != null && stepsDone != null) {
            task.steps.clear()
            stepsText.forEachIndexed { i, t -> task.steps.add(Step(t, stepsDone.getOrElse(i) { false })) }
        }
        b.getString("draft_attachments")?.let {
            task.attachments.clear()
            task.attachments.addAll(TaskEntity.parseAttachments(it))
        }
    }

    // ---------- Шапка ----------

    private fun buildHeader(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(8), dp(10))
        }
        val back = FrameLayout(this).apply {
            background = circleBg(Pal.TASK_CARD)
            foreground = ripple()
            isClickable = true
            setOnClickListener { finish() }
            addView(ImageView(this@TaskActivity).apply {
                setImageResource(R.drawable.ic_back)
                setColorFilter(Pal.TEXT)
            }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        }
        row.addView(back, LinearLayout.LayoutParams(dp(44), dp(44)))

        val middle = FrameLayout(this)
        pathView = label("", 17f, Pal.TEXT).apply {
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { pickList() }
        }
        middle.addView(pathView, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_VERTICAL))
        searchEdit = EditText(this).apply {
            hint = "Поиск в потоке"
            setTextColor(Pal.TEXT)
            setHintTextColor(Pal.DIM)
            textSize = 16f
            background = roundBg(Pal.TASK_CARD, 20)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            visibility = View.GONE
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) = panel.setFilter(s?.toString().orEmpty())
            })
        }
        middle.addView(searchEdit, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_VERTICAL))
        row.addView(middle, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(14); marginEnd = dp(4) })

        row.addView(icon(R.drawable.ic_search, Pal.TEXT, box = 44, pad = 11) { toggleSearch() })
        row.addView(icon(R.drawable.ic_more, Pal.TEXT, box = 44, pad = 11) { showOptionsMenu(it) })
        return row
    }

    private fun toggleSearch() {
        val open = searchEdit.visibility != View.VISIBLE
        searchEdit.visibility = if (open) View.VISIBLE else View.GONE
        pathView.visibility = if (open) View.GONE else View.VISIBLE
        if (open) {
            searchEdit.requestFocus()
            showKeyboard(searchEdit)
        } else {
            searchEdit.text.clear()
            hideKeyboard(searchEdit)
        }
    }

    // ---------- Название ----------

    private fun buildTitleRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }
        titleRing = FrameLayout(this).apply {
            isClickable = true
            setOnClickListener { onTitleCheck() }
        }
        titleGlyph = ImageView(this).apply {
            setImageResource(R.drawable.ic_check_bold)
            setColorFilter(Color.WHITE)
        }
        titleRing.addView(titleGlyph, FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
        row.addView(titleRing, LinearLayout.LayoutParams(dp(26), dp(26)).apply { topMargin = dp(12) })
        titleEdit = EditText(this).apply {
            setText(task.title)
            hint = "Название задачи..."
            setTextColor(Pal.TEXT)
            setHintTextColor(Pal.SYNTAX)
            textSize = 22f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = null
            setLineSpacing(0f, 1.1f)
            setPadding(dp(14), dp(8), 0, dp(8))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        row.addView(titleEdit, LinearLayout.LayoutParams(0, WRAP, 1f))
        return row
    }

    private fun refreshPath() {
        val list = listStore.findList(task.listId)
        val where = list?.name ?: "Входящие"
        val what = if (saved) "Задача" else "Новая задача"
        pathView.text = android.text.SpannableStringBuilder().apply {
            append(where)
            setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, length, 0)
            val start = length
            append(" · $what")
            setSpan(android.text.style.ForegroundColorSpan(Pal.DIM), start, length, 0)
        }
    }

    private fun isDone() = task.completed != null || folder == Folder.DONE

    private fun refreshAll() {
        refreshPath()
        val done = isDone()
        titleRing.background = if (done) circleBg(Pal.GREEN_FILL) else ringCircleBg(if (task.starred) Pal.RED else Pal.DIM, 2f)
        titleGlyph.visibility = if (done) View.VISIBLE else View.GONE
        titleEdit.setTextColor(if (done) Pal.DONE else Pal.TEXT)
        titleEdit.strike(done)
        noteView.text = task.note
        noteView.visibility = if (task.note.isBlank()) View.GONE else View.VISIBLE
        renderChips()
    }

    // ---------- Чипсы параметров ----------

    private fun chip(text: String, active: Boolean, leadIcon: Int? = null, trailIcon: Int? = null, leadView: View? = null,
                     onClear: (() -> Unit)? = null, onClick: () -> Unit): View =
        paramChip(text, active, leadIcon, trailIcon, leadView, onClear, onClick)

    private fun renderChips() {
        chipsRow.removeAllViews()
        val due = task.due
        chipsRow.addView(
            if (due == null) chip("+ Дата", false) { openDueSheet() }
            else chip(Fmt.dueWord(due).replaceFirstChar { it.uppercase() }, true,
                onClear = { task.due = null; task.repeat = null; task.remindAt = null; refreshAll() }) { openDueSheet() }
        )
        val remind = task.remindAt
        chipsRow.addView(
            if (remind == null) chip("+ Время", false) { pickRemindTime() }
            else chip(Fmt.timeOnly(remind), true, onClear = { task.remindAt = null; refreshAll() }) { pickRemindTime() }
        )
        val rep = task.repeat
        chipsRow.addView(
            if (rep == null) chip("+ Повтор", false) { openRepeatPicker() }
            else chip(Fmt.repeat(rep), true, onClear = { task.repeat = null; refreshAll() }) { openRepeatPicker() }
        )
        val list = listStore.findList(task.listId)
        chipsRow.addView(
            if (list == null) chip("Входящие", false, leadIcon = R.drawable.ic_inbox, trailIcon = R.drawable.ic_chevron_down) { pickList() }
            else chip(list.name, true, leadView = ListIcon.create(this, list, 22, 12f), trailIcon = R.drawable.ic_chevron_down) { pickList() }
        )
        for (tag in Tags.extract(titleEdit.text.toString(), task.note)) {
            chipsRow.addView(chip("#$tag", false) { pickTags() })
        }
        task.completed?.let { c ->
            chipsRow.addView(label("Выполнено · ${Fmt.dateTime(c)}", 13f, Pal.GREEN_FILL).apply {
                background = roundBg(Pal.GREEN_TINT_BG, 12)
                setPadding(dp(12), dp(8), dp(12), dp(8))
            })
        }
    }

    // ---------- Подзадачи ----------

    private fun buildStepsCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(Pal.TASK_CARD, 20)
            setPadding(dp(16), dp(14), dp(16), dp(10))
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        stepsHeader = label("ПОДЗАДАЧИ", 13f, Pal.DIM, bold = true).apply { letterSpacing = 0.06f }
        head.addView(stepsHeader, LinearLayout.LayoutParams(0, WRAP, 1f))
        stepsTrack = FrameLayout(this).apply { background = roundBg(Pal.GREEN_TRACK, 3) }
        stepsFill = View(this).apply { background = roundBg(Pal.GREEN_FILL, 3) }
        stepsTrack.addView(stepsFill, FrameLayout.LayoutParams(0, MATCH))
        head.addView(stepsTrack, LinearLayout.LayoutParams(dp(72), dp(6)))
        card.addView(head, LinearLayout.LayoutParams(MATCH, WRAP))

        stepsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(stepsBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })

        newStepEdit = EditText(this).apply {
            hint = "Новая подзадача"
            setTextColor(Pal.TEXT)
            setHintTextColor(Pal.SYNTAX)
            textSize = 16f
            background = null
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE
            setPadding(dp(38), dp(10), 0, dp(10))
            visibility = View.GONE
            setOnEditorActionListener { v, _, _ ->
                val t = v.text.toString().trim()
                if (t.isNotEmpty()) {
                    task.steps.add(Step(t))
                    v.text = ""
                    renderSteps()
                } else {
                    visibility = View.GONE
                    hideKeyboard(this)
                }
                true
            }
        }
        card.addView(newStepEdit, LinearLayout.LayoutParams(MATCH, WRAP))

        val add = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(8))
            isClickable = true
            setOnClickListener {
                newStepEdit.visibility = View.VISIBLE
                newStepEdit.requestFocus()
                showKeyboard(newStepEdit)
            }
            addView(ImageView(this@TaskActivity).apply {
                setImageResource(R.drawable.ic_add)
                setColorFilter(Pal.LINK_BLUE)
            }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(10) })
            addView(label("Добавить подзадачу", 15.5f, Pal.LINK_BLUE, bold = true))
        }
        card.addView(add, LinearLayout.LayoutParams(WRAP, WRAP))
        return card
    }

    private fun renderSteps() {
        stepsBox.removeAllViews()
        val total = task.steps.size
        val done = task.steps.count { it.done }
        stepsHeader.text = if (total == 0) "ПОДЗАДАЧИ" else "ПОДЗАДАЧИ · $done ИЗ $total"
        stepsTrack.visibility = if (total == 0) View.GONE else View.VISIBLE
        stepsTrack.post {
            val w = if (total == 0) 0 else (stepsTrack.width * done / total)
            stepsFill.layoutParams = stepsFill.layoutParams.apply { width = w }
        }
        task.steps.forEachIndexed { i, s -> stepsBox.addView(stepRow(i, s), LinearLayout.LayoutParams(MATCH, WRAP)) }
    }

    private fun stepRow(index: Int, step: Step): View {
        val st = stepStreams[step.text]
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            background = ripple()
            isClickable = true
            setOnClickListener { openStep(index) }
            setOnLongClickListener { stepActions(index); true }
        }
        val ring = FrameLayout(this).apply {
            background = if (step.done) circleBg(Pal.GREEN_FILL) else ringCircleBg(Pal.DIM, 1.8f)
            isClickable = true
            setOnClickListener {
                step.done = !step.done
                renderSteps()
            }
            if (step.done) addView(ImageView(this@TaskActivity).apply {
                setImageResource(R.drawable.ic_check_bold)
                setColorFilter(Color.WHITE)
            }, FrameLayout.LayoutParams(dp(13), dp(13), Gravity.CENTER))
        }
        row.addView(ring, LinearLayout.LayoutParams(dp(24), dp(24)))

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(label(step.text, 16f, if (step.done) Pal.DONE else Pal.TEXT).apply {
            if (!step.done) typeface = Pal.FONT_MEDIUM
            strike(step.done)
        })
        val note = st?.note.orEmpty()
        if (!step.done && note.isNotBlank()) {
            col.addView(label(note, 13.5f, Pal.DIM).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(2) })
        }
        row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(14); marginEnd = dp(6) })

        if (!step.done) {
            st?.commentsCount?.takeIf { it > 0 }?.let { row.addView(counter(R.drawable.ic_comment, it)) }
            st?.attachmentsCount?.takeIf { it > 0 }?.let { row.addView(counter(R.drawable.ic_attach, it)) }
            row.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_chevron_right)
                setColorFilter(Pal.DIM)
            }, LinearLayout.LayoutParams(dp(20), dp(20)))
        }
        return row
    }

    private fun counter(iconRes: Int, n: Int): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, dp(10), 0)
        addView(ImageView(this@TaskActivity).apply {
            setImageResource(iconRes)
            setColorFilter(Pal.DIM)
        }, LinearLayout.LayoutParams(dp(16), dp(16)))
        addView(label("$n", 13.5f, Pal.DIM), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(4) })
    }

    private fun stepActions(index: Int) {
        val step = task.steps.getOrNull(index) ?: return
        PaperModal.actions(this, step.text, listOf("Переименовать", "Удалить подзадачу")) { which ->
            when (which) {
                0 -> PaperModal.input(this, "Подзадача", initialValue = step.text, saveText = "Сохранить") { v ->
                    val t = v.trim()
                    if (t.isEmpty() || t == step.text) return@input
                    val old = step.text
                    step.text = t
                    renameStream(old, t)
                }
                1 -> PaperModal.confirm(this, "Удалить подзадачу?", "«${step.text}» и её поток будут удалены.",
                    confirmText = "Удалить", destructive = true) {
                    task.steps.remove(step)
                    val key = step.text
                    uiScope.launch {
                        withContext(TaskStreamStore.io) { TaskStreamStore.removeStep(this@TaskActivity, task.id, key) }
                        reloadStepStreams()
                    }
                }
            }
        }
    }

    private fun renameStream(old: String, new: String) {
        uiScope.launch {
            withContext(TaskStreamStore.io) { TaskStreamStore.renameStep(this@TaskActivity, task.id, old, new) }
            reloadStepStreams()
        }
    }

    private suspend fun reloadStepStreams() {
        stepStreams = withContext(TaskStreamStore.io) { TaskStreamStore.load(this@TaskActivity, task.id).steps }
        renderSteps()
    }

    private fun openStep(index: Int) {
        val step = task.steps.getOrNull(index) ?: return
        persist()
        if (!saved) {
            paperToast("Сначала введите название задачи")
            titleEdit.requestFocus()
            return
        }
        @Suppress("DEPRECATION")
        startActivityForResult(
            Intent(this, SubtaskActivity::class.java)
                .putExtra(SubtaskActivity.EXTRA_TASK_ID, task.id)
                .putExtra(SubtaskActivity.EXTRA_TASK_TITLE, task.title)
                .putExtra(SubtaskActivity.EXTRA_STEP_INDEX, index)
                .putExtra(SubtaskActivity.EXTRA_STEP_TEXT, step.text)
                .putExtra(SubtaskActivity.EXTRA_STEP_DONE, step.done),
            REQ_STEP
        )
    }

    // ---------- Поток ----------

    private fun onStreamChanged() {
        // Файлы и фото дублируются во вложения задачи (.md / синхронизация).
        val paths = task.attachments.mapTo(HashSet()) { it.uri }
        msgs.filter { it.isAttachment && it.path !in paths }.forEach { task.attachments.add(it.toAttachment()) }
        val snapshot = msgs.toList()
        uiScope.launch(TaskStreamStore.io) { TaskStreamStore.saveMsgs(this@TaskActivity, task.id, snapshot) }
        persist()
    }

    private fun scrollToEnd() {
        scroll.post { scroll.smoothScrollTo(0, scroll.getChildAt(0).height) }
    }

    // ---------- Меню и параметры ----------

    private fun showOptionsMenu(anchor: View) {
        val done = isDone()
        val items = mutableListOf(
            PaperMenuItem(if (done) "Вернуть в активные" else "Завершить задачу", R.drawable.ic_check) { onTitleCheck() },
            PaperMenuItem(
                if (task.starred) "Убрать из избранного" else "Добавить в избранное",
                if (task.starred) R.drawable.ic_star_filled else R.drawable.ic_star
            ) {
                task.starred = !task.starred
                refreshAll()
            },
            PaperMenuItem(if (task.note.isBlank()) "Добавить описание" else "Изменить описание", R.drawable.ic_doc) { editNote() },
            PaperMenuItem("Список", R.drawable.ic_inbox) { pickList() },
            PaperMenuItem("Теги", R.drawable.ic_tag, isDividerAfter = true) { pickTags() },
            PaperMenuItem("Удалить в корзину", R.drawable.ic_delete) { deleteTask() }
        )
        showPaperMenu(anchor, items)
    }

    private fun editNote() {
        PaperModal.input(this, "Описание", hint = "Детали, шаги или заметки...", initialValue = task.note, saveText = "Сохранить") {
            task.note = it.trim()
            refreshAll()
        }
    }

    private fun openDueSheet() = PaperModal.dueSheet(this, task.due) { task.due = it; refreshAll() }

    private fun pickRemindTime() {
        val date = task.remindAt?.toLocalDate() ?: task.due ?: LocalDate.now()
        val base = task.remindAt?.toLocalTime() ?: LocalTime.now().plusHours(1).withMinute(0)
        PaperModal.pickTime(this, base) { t ->
            if (task.due == null) task.due = date
            task.remindAt = LocalDateTime.of(task.due ?: date, t)
            refreshAll()
            ensureNotificationPermission()
        }
    }

    private fun openRepeatPicker() {
        RepeatDialog.show(this, task.repeat, task.due ?: LocalDate.now()) { r ->
            task.repeat = r
            if (r != null && task.due == null) task.due = LocalDate.now()
            refreshAll()
        }
    }

    private fun pickList() {
        val lists = listStore.getLists()
        val labels = listOf("📥 Входящие") + lists.map { "${it.icon} ${it.name}" }
        PaperModal.actions(this, "Выберите список", labels) { which ->
            task.listId = if (which == 0) null else lists[which - 1].id
            refreshAll()
        }
    }

    private fun pickTags() {
        uiScope.launch {
            val knownTags = store.allTags()
            val currentTags = Tags.extract(titleEdit.text.toString(), task.note).toMutableSet()
            val allOptions = (knownTags + currentTags).distinct().sorted()
            val checked = BooleanArray(allOptions.size) { i -> allOptions[i] in currentTags }
            PaperModal.multiChoice(
                ctx = this@TaskActivity,
                title = "Теги",
                options = allOptions.map { "#$it" },
                checked = checked,
                inputHint = "Новый тег (например: работа)"
            ) { typedText ->
                val nextTags = linkedSetOf<String>()
                for (i in allOptions.indices) if (checked[i]) nextTags.add(allOptions[i])
                nextTags.addAll(
                    typedText.split(',', ' ').map { it.trim().removePrefix("#").lowercase() }
                        .filter { it.isNotEmpty() && it[0].isLetter() }
                )
                for (old in currentTags) if (old !in nextTags) removeTag(old)
                for (added in nextTags) if (added !in currentTags) {
                    task.note = if (task.note.isBlank()) "#$added" else "${task.note.trimEnd()} #$added"
                }
                refreshAll()
            }
        }
    }

    private fun removeTag(tag: String) {
        val regex = Regex("""(^|\s)#${Regex.escape(tag)}(?=\s|$)""", RegexOption.IGNORE_CASE)
        titleEdit.setText(titleEdit.text.toString().replace(regex, " ").trim().replace(WHITESPACE_REGEX, " "))
        task.note = task.note.replace(regex, " ").trim().replace(WHITESPACE_REGEX, " ")
    }

    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF_PERM)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        when (requestCode) {
            REQ_NOTIF_PERM -> if (!granted) {
                paperToast("Разрешите уведомления в настройках, чтобы получать напоминания", isLong = true)
            }
            StreamPanel.REQ_AUDIO -> panel.onAudioPermission(granted)
            else -> attacher.onPermissionResult(requestCode)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (attacher.onActivityResult(requestCode, resultCode, data)) return
        if (requestCode == REQ_STEP) {
            if (resultCode == RESULT_OK && data != null) {
                val i = data.getIntExtra(SubtaskActivity.EXTRA_STEP_INDEX, -1)
                val step = task.steps.getOrNull(i)
                val oldText = data.getStringExtra(SubtaskActivity.EXTRA_STEP_OLD_TEXT)
                if (step != null && step.text == oldText) {
                    step.done = data.getBooleanExtra(SubtaskActivity.EXTRA_STEP_DONE, step.done)
                    data.getStringExtra(SubtaskActivity.EXTRA_STEP_TEXT)?.takeIf { it.isNotBlank() }?.let { step.text = it }
                    persist()
                }
            }
            uiScope.launch { reloadStepStreams() }
        }
    }

    // ---------- Сохранение ----------

    private fun collect() {
        val t = titleEdit.text.toString().replace('\n', ' ').trim()
        task.title = if (t.isEmpty() && saved) "Без названия" else t
        task.steps.removeAll { it.text.isBlank() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        collect()
        outState.putString("task_id", task.id)
        outState.putString("draft_title", titleEdit.text.toString())
        outState.putString("draft_note", task.note)
        task.due?.let { outState.putString("draft_due", it.toString()) }
        task.remindAt?.let { outState.putString("draft_remind", it.toString()) }
        outState.putBoolean("saved", saved)
        outState.putStringArrayList("steps_text", ArrayList(task.steps.map { it.text }))
        outState.putBooleanArray("steps_done", task.steps.map { it.done }.toBooleanArray())
        outState.putString("draft_attachments", TaskEntity.formatAttachments(task.attachments))
    }

    private fun persist() {
        if (skipSave) return
        collect()
        if (task.title.isBlank()) return
        store.saveAsync(task, folder, requireExisting = saved)
        saved = true
        refreshPath()
    }

    override fun onPause() {
        super.onPause()
        panel.release()
        persist()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Черновик без названия так и не сохранили — убираем его поток и файлы.
        if (!saved && !isChangingConfigurations) {
            val id = task.id
            val app = applicationContext
            CoroutineScope(TaskStreamStore.io).launch { TaskStreamStore.delete(app, id) }
        }
        uiScope.cancel()
    }

    private fun onTitleCheck() {
        persist()
        if (!saved) return
        when (folder) {
            Folder.PLANNED -> store.completeAsync(task.id)
            Folder.DONE -> store.restoreAsync(task.id)
            else -> {}
        }
        skipSave = true
        finish()
    }

    private fun deleteTask() {
        skipSave = true
        if (saved) store.trashAsync(task.id)
        finish()
    }
}
