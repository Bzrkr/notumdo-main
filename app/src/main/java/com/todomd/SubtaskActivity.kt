package com.todomd

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * «Поток подзадачи»: лента сообщений, файлов, фото и голосовых одной подзадачи.
 * Состояние подзадачи (выполнено / новый текст) возвращается в [TaskActivity] через setResult.
 */
class SubtaskActivity : Activity() {
    companion object {
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_TASK_TITLE = "task_title"
        const val EXTRA_STEP_INDEX = "step_index"
        const val EXTRA_STEP_TEXT = "step_text"
        const val EXTRA_STEP_OLD_TEXT = "step_old_text"
        const val EXTRA_STEP_DONE = "step_done"
    }

    private lateinit var taskId: String
    private lateinit var originalText: String
    private lateinit var key: String
    private var stepIndex = -1
    private var done = false
    private var note = ""

    private lateinit var titleView: TextView
    private lateinit var overline: TextView
    private lateinit var titleBox: LinearLayout
    private lateinit var searchEdit: EditText
    private lateinit var noteView: TextView
    private lateinit var scroll: ScrollView
    private lateinit var panel: StreamPanel
    private lateinit var attacher: StreamAttacher

    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val msgs = mutableListOf<StreamMsg>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupSystemBars(Pal.BG)
        taskId = intent.getStringExtra(EXTRA_TASK_ID).orEmpty()
        originalText = intent.getStringExtra(EXTRA_STEP_TEXT).orEmpty()
        if (taskId.isEmpty() || originalText.isEmpty()) {
            finish()
            return
        }
        stepIndex = intent.getIntExtra(EXTRA_STEP_INDEX, -1)
        key = savedInstanceState?.getString("key") ?: originalText
        done = savedInstanceState?.getBoolean("done") ?: intent.getBooleanExtra(EXTRA_STEP_DONE, false)

        val st = TaskStreamStore.load(this, taskId).steps[key]
        note = st?.note.orEmpty()
        st?.msgs?.let { msgs.addAll(it) }

        panel = StreamPanel(
            act = this,
            scope = uiScope,
            msgs = msgs,
            onChanged = ::save,
            onDeleted = { m -> if (m.path.isNotEmpty()) Store.get(this).deleteAttachmentFile(m.path) },
            onAttach = { attacher.open() },
            onScrollToEnd = { scroll.post { scroll.smoothScrollTo(0, scroll.getChildAt(0).height) } }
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
            setPadding(dp(16), dp(4), dp(16), dp(16))
        }
        noteView = label("", 15f, Pal.DIM).apply {
            setLineSpacing(0f, 1.25f)
            setPadding(0, 0, 0, dp(8))
            setOnClickListener { editNote() }
        }
        content.addView(noteView, LinearLayout.LayoutParams(MATCH, WRAP))
        content.addView(streamDivider("ПОТОК ПОДЗАДАЧИ"), LinearLayout.LayoutParams(MATCH, WRAP).apply {
            topMargin = dp(6); bottomMargin = dp(12)
        })
        content.addView(panel.feed, LinearLayout.LayoutParams(MATCH, WRAP))
        scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(content)
        }
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(panel.inputBar, LinearLayout.LayoutParams(MATCH, WRAP))
        setContentView(root)

        refreshHeader()
        panel.render()
        if (msgs.isNotEmpty()) scroll.post { scroll.scrollTo(0, scroll.getChildAt(0).height) }
    }

    private fun buildHeader(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(8), dp(10))
        }
        row.addView(FrameLayout(this).apply {
            background = circleBg(Pal.TASK_CARD)
            foreground = ripple()
            isClickable = true
            setOnClickListener { finish() }
            addView(ImageView(this@SubtaskActivity).apply {
                setImageResource(R.drawable.ic_back)
                setColorFilter(Pal.TEXT)
            }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(44), dp(44)))

        val middle = FrameLayout(this)
        titleBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        overline = label(intent.getStringExtra(EXTRA_TASK_TITLE).orEmpty(), 13f, Pal.DIM).apply {
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
        }
        titleView = label("", 19f, Pal.TEXT, bold = true).apply {
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { rename() }
        }
        titleBox.addView(overline)
        titleBox.addView(titleView, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(1) })
        middle.addView(titleBox, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_VERTICAL))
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
        row.addView(icon(R.drawable.ic_more, Pal.TEXT, box = 44, pad = 11) { showMenu(it) })
        return row
    }

    private fun refreshHeader() {
        titleView.text = key
        titleView.setTextColor(if (done) Pal.DONE else Pal.TEXT)
        titleView.strike(done)
        noteView.text = note
        noteView.visibility = if (note.isBlank()) View.GONE else View.VISIBLE
        updateResult()
    }

    private fun toggleSearch() {
        val open = searchEdit.visibility != View.VISIBLE
        searchEdit.visibility = if (open) View.VISIBLE else View.GONE
        titleBox.visibility = if (open) View.GONE else View.VISIBLE
        if (open) {
            searchEdit.requestFocus()
            showKeyboard(searchEdit)
        } else {
            searchEdit.text.clear()
            hideKeyboard(searchEdit)
        }
    }

    private fun showMenu(anchor: View) {
        showPaperMenu(anchor, listOf(
            PaperMenuItem(if (done) "Вернуть в работу" else "Отметить выполненной", R.drawable.ic_check) {
                done = !done
                refreshHeader()
            },
            PaperMenuItem(if (note.isBlank()) "Добавить описание" else "Изменить описание", R.drawable.ic_doc) { editNote() },
            PaperMenuItem("Переименовать", R.drawable.ic_edit) { rename() }
        ))
    }

    private fun editNote() {
        PaperModal.input(this, "Описание подзадачи", hint = "Короткая подпись под подзадачей", initialValue = note, saveText = "Сохранить") {
            note = it.trim()
            refreshHeader()
            save()
        }
    }

    private fun rename() {
        PaperModal.input(this, "Подзадача", initialValue = key, saveText = "Сохранить") { v ->
            val t = v.trim()
            if (t.isEmpty() || t == key) return@input
            val old = key
            key = t
            refreshHeader()
            uiScope.launch(TaskStreamStore.io) { TaskStreamStore.renameStep(this@SubtaskActivity, taskId, old, t) }
        }
    }

    private fun save() {
        val k = key
        val n = note
        val snapshot = msgs.toList()
        uiScope.launch(TaskStreamStore.io) { TaskStreamStore.saveStep(this@SubtaskActivity, taskId, k, n, snapshot) }
    }

    private fun updateResult() {
        setResult(RESULT_OK, Intent()
            .putExtra(EXTRA_STEP_INDEX, stepIndex)
            .putExtra(EXTRA_STEP_OLD_TEXT, originalText)
            .putExtra(EXTRA_STEP_TEXT, key)
            .putExtra(EXTRA_STEP_DONE, done))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("key", key)
        outState.putBoolean("done", done)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == StreamPanel.REQ_AUDIO) {
            panel.onAudioPermission(grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED)
        } else attacher.onPermissionResult(requestCode)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        attacher.onActivityResult(requestCode, resultCode, data)
    }

    override fun onPause() {
        super.onPause()
        if (::panel.isInitialized) panel.release()
    }

    override fun onDestroy() {
        super.onDestroy()
        uiScope.cancel()
    }
}
