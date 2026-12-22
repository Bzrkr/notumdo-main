package com.todomd

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import com.todomd.data.MedicalEntryEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalTime

/**
 * Форма записи медкарты («Приём врача», «Анализ», «Диагностика») с полями, чипсами даты/времени/повтора
 * и потоком сообщений, как у задачи. Значения полей берутся из истории прошлых записей того же типа.
 */
class MedicalEntryActivity : Activity() {

    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_TYPE = "type"
    }

    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val msgs = mutableListOf<StreamMsg>()

    private lateinit var type: MedType
    private lateinit var entry: MedicalEntryEntity
    private var isNew = true

    private lateinit var kindEdit: EditText
    private lateinit var doctorEdit: EditText
    private lateinit var placeEdit: EditText
    private lateinit var chipsRow: FlowRow
    private lateinit var scroll: ScrollView
    private lateinit var panel: StreamPanel
    private lateinit var attacher: StreamAttacher

    private val history = mutableMapOf<EditText, List<String>>()
    private val suggestRows = mutableMapOf<EditText, FlowRow>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupSystemBars(Pal.BG)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        val id = savedInstanceState?.getString("entry_id") ?: intent.getStringExtra(EXTRA_ID)
        val existing = id?.let { runBlocking { MedStore.entry(this@MedicalEntryActivity, it) } }
        isNew = existing == null
        type = MedType.of(existing?.type ?: intent.getStringExtra(EXTRA_TYPE))
        entry = existing ?: MedicalEntryEntity(id = id ?: newId(), type = type.key, dateIso = LocalDate.now().toString())

        msgs.addAll(TaskStreamStore.load(this, entry.id).msgs)
        msgs.sortBy { it.time }
        panel = StreamPanel(
            act = this,
            scope = uiScope,
            msgs = msgs,
            onChanged = ::onStreamChanged,
            onDeleted = { m -> if (m.path.isNotEmpty()) Store.get(this).deleteAttachmentFile(m.path) },
            onAttach = { hideKeyboard(kindEdit); attacher.open() },
            onScrollToEnd = { scroll.post { scroll.smoothScrollTo(0, scroll.getChildAt(0).height) } }
        )
        attacher = StreamAttacher(this, uiScope, caption = { panel.takeCaption() }) { list -> list.forEach { panel.add(it) } }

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

        kindEdit = medInput(type.kindHint, entry.kind)
        doctorEdit = medInput("ФИО врача", entry.doctor)
        placeEdit = medInput(type.placeHint, entry.place)
        addField(content, type.kindLabel, kindEdit)
        if (type.hasDoctor) addField(content, "Врач", doctorEdit)
        addField(content, "Место", placeEdit)

        chipsRow = FlowRow(this, hGapDp = 8, vGapDp = 8)
        content.addView(chipsRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
        content.addView(streamDivider("ПОТОК ЗАДАЧИ"), LinearLayout.LayoutParams(MATCH, WRAP).apply {
            topMargin = dp(20); bottomMargin = dp(12)
        })
        content.addView(panel.feed, LinearLayout.LayoutParams(MATCH, WRAP))
        root.addView(panel.inputBar, LinearLayout.LayoutParams(MATCH, WRAP))
        setContentView(root)

        renderChips()
        panel.render()
        loadHistory()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("entry_id", entry.id)
    }

    override fun onPause() {
        persist()
        super.onPause()
    }

    override fun onDestroy() {
        panel.release()
        uiScope.cancel()
        super.onDestroy()
    }

    // ---------- Шапка и поля ----------

    private fun buildHeader(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(10), dp(10), dp(10))
        addView(icon(R.drawable.ic_back, Pal.TEXT, box = 44, pad = 11) { finish() })
        addView(label(type.formTitle, 22f, Pal.TEXT), LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(6) })
        addView(icon(R.drawable.ic_check_bold, Pal.TEXT, box = 44, pad = 11) { persist(); finish() })
    }

    private fun addField(parent: LinearLayout, title: String, edit: EditText) {
        parent.addView(medField(title, edit), LinearLayout.LayoutParams(MATCH, WRAP))
        val suggest = FlowRow(this, hGapDp = 8, vGapDp = 8)
        suggestRows[edit] = suggest
        parent.addView(suggest, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8); bottomMargin = dp(14) })
        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = renderSuggestions(edit)
        })
    }

    // ---------- Автоподстановка из истории ----------

    private fun loadHistory() {
        uiScope.launch {
            history[kindEdit] = MedStore.kinds(this@MedicalEntryActivity, type)
            history[doctorEdit] = MedStore.doctors(this@MedicalEntryActivity, type)
            history[placeEdit] = MedStore.places(this@MedicalEntryActivity, type)
            // Новая запись: «Место» берём из последней записи этого типа.
            if (isNew && placeEdit.text.isBlank()) history[placeEdit]?.firstOrNull()?.let { placeEdit.setText(it) }
            listOf(kindEdit, doctorEdit, placeEdit).forEach { renderSuggestions(it) }
        }
    }

    private fun renderSuggestions(edit: EditText) {
        val row = suggestRows[edit] ?: return
        row.removeAllViews()
        val typed = edit.text.toString().trim()
        val items = history[edit].orEmpty()
            .filter { !it.equals(typed, ignoreCase = true) && it.contains(typed, ignoreCase = true) }
            .take(5)
        items.forEach { value ->
            row.addView(label(value, 13.5f, Pal.SEG_TEXT).apply {
                background = roundBg(Pal.TASK_CARD, 100)
                setPadding(dp(12), dp(6), dp(12), dp(6))
                isClickable = true
                setOnClickListener { applySuggestion(edit, value) }
            })
        }
        row.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun applySuggestion(edit: EditText, value: String) {
        edit.setText(value)
        edit.setSelection(value.length)
        if (edit !== doctorEdit) return
        // Врач выбран из истории: подставляем его специализацию и место, если они ещё пусты.
        uiScope.launch {
            val last = MedStore.lastByDoctor(this@MedicalEntryActivity, type, value) ?: return@launch
            if (kindEdit.text.isBlank()) kindEdit.setText(last.kind)
            if (placeEdit.text.isBlank() || placeEdit.text.toString() == history[placeEdit]?.firstOrNull()) placeEdit.setText(last.place)
        }
    }

    // ---------- Чипсы даты, времени, повтора ----------

    private fun renderChips() {
        chipsRow.removeAllViews()
        val date = entry.date
        chipsRow.addView(paramChip(Fmt.dueWord(date).replaceFirstChar { it.uppercase() }, true) {
            PaperModal.dueSheet(this, date) { entry = entry.copy(dateIso = it.toString()); renderChips() }
        })
        chipsRow.addView(
            if (entry.timeHm.isBlank()) paramChip("+ Время", false) { pickTime() }
            else paramChip(entry.timeHm, true, onClear = { entry = entry.copy(timeHm = ""); renderChips() }) { pickTime() }
        )
        val rep = entry.repeat
        chipsRow.addView(
            if (rep == null) paramChip("+ Повтор", false) { pickRepeat() }
            else paramChip(Fmt.repeat(rep), true, onClear = { entry = entry.withRepeat(null); renderChips() }) { pickRepeat() }
        )
    }

    private fun pickTime() {
        val base = runCatching { LocalTime.parse(entry.timeHm) }.getOrDefault(LocalTime.now().plusHours(1).withMinute(0))
        PaperModal.pickTime(this, base) { t ->
            entry = entry.copy(timeHm = "%02d:%02d".format(t.hour, t.minute))
            renderChips()
        }
    }

    private fun pickRepeat() {
        RepeatDialog.show(this, entry.repeat, entry.date) { r -> entry = entry.withRepeat(r); renderChips() }
    }

    // ---------- Сохранение ----------

    private fun onStreamChanged() {
        val snapshot = msgs.toList()
        uiScope.launch(TaskStreamStore.io) { TaskStreamStore.saveMsgs(this@MedicalEntryActivity, entry.id, snapshot) }
        persist()
    }

    /** Записать форму в БД; пустая новая запись без потока не сохраняется. */
    private fun persist() {
        val e = entry.copy(
            kind = kindEdit.text.toString().trim(),
            doctor = if (type.hasDoctor) doctorEdit.text.toString().trim() else "",
            place = placeEdit.text.toString().trim()
        )
        if (isNew && e.kind.isEmpty() && e.doctor.isEmpty() && e.place.isEmpty() && msgs.isEmpty()) return
        entry = e
        isNew = false
        runBlocking { MedStore.save(this@MedicalEntryActivity, e) }
    }

    // ---------- Результаты системных окон ----------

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
}
