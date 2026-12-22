package com.todomd

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.graphics.ColorUtils
import com.todomd.data.MedicalCardEntity
import com.todomd.data.MedicalEntryEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Главный экран «Медкарта»: медданные, фильтры, лента услуг по месяцам и добавление записи. */
class MedicalActivity : Activity() {

    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var card = MedicalCardEntity()
    private var entries: List<MedicalEntryEntity> = emptyList()
    private var attachCounts: Map<String, Int> = emptyMap()
    private var filter: MedType? = null
    private var query = ""

    private lateinit var searchEdit: EditText
    private lateinit var content: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupSystemBars(Pal.BG)

        val root = FrameLayout(this).apply {
            setBackgroundColor(Pal.BG)
            fitsSystemWindows = true
        }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(buildHeader(), LinearLayout.LayoutParams(MATCH, WRAP))
        searchEdit = EditText(this).apply {
            hint = "Поиск по медкарте"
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
                override fun afterTextChanged(s: Editable?) { query = s?.toString().orEmpty().trim(); render() }
            })
        }
        column.addView(searchEdit, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            marginStart = dp(16); marginEnd = dp(16); bottomMargin = dp(8)
        })
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(96))
        }
        column.addView(ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(content)
        }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))

        root.addView(FrameLayout(this).apply {
            background = circleBg(Pal.BLUE_BTN)
            foreground = ripple()
            isClickable = true
            elevation = dp(6).toFloat()
            setOnClickListener { pickType() }
            addView(icon(R.drawable.ic_add, Color.WHITE, box = 56, pad = 15), FrameLayout.LayoutParams(dp(56), dp(56)))
        }, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = dp(18); bottomMargin = dp(22)
        })
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        uiScope.launch {
            card = MedStore.card(this@MedicalActivity)
            entries = MedStore.entries(this@MedicalActivity)
            attachCounts = withContext(TaskStreamStore.io) {
                entries.associate { e ->
                    e.id to TaskStreamStore.load(this@MedicalActivity, e.id).msgs.count { it.isAttachment }
                }
            }
            render()
        }
    }

    override fun onDestroy() {
        uiScope.cancel()
        super.onDestroy()
    }

    // ---------- Шапка ----------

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
            addView(icon(R.drawable.ic_back, Pal.TEXT, box = 44, pad = 11), FrameLayout.LayoutParams(dp(44), dp(44)))
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        row.addView(icon(R.drawable.ic_medical, Pal.RED, box = 28, pad = 0),
            LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginStart = dp(14) })
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(label("Медкарта", 19f, Pal.TEXT, bold = true))
        titles.addView(label("Личные медицинские данные", 13f, Pal.DIM))
        row.addView(titles, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(12) })
        row.addView(icon(R.drawable.ic_search, Pal.TEXT, box = 44, pad = 11) { toggleSearch() })
        row.addView(icon(R.drawable.ic_more, Pal.TEXT, box = 44, pad = 11) {
            showPaperMenu(it, listOf(PaperMenuItem("Редактировать медданные", R.drawable.ic_edit) { editCard() }))
        })
        return row
    }

    private fun toggleSearch() {
        val show = searchEdit.visibility != View.VISIBLE
        searchEdit.visibility = if (show) View.VISIBLE else View.GONE
        if (show) { searchEdit.requestFocus(); showKeyboard(searchEdit) } else { searchEdit.setText(""); hideKeyboard(searchEdit) }
    }

    // ---------- Содержимое ----------

    private fun render() {
        content.removeAllViews()
        content.addView(buildCardPanel(), LinearLayout.LayoutParams(MATCH, WRAP))
        content.addView(buildFilters(), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(16) })

        val shown = entries.filter { e ->
            (filter == null || e.type == filter!!.key) &&
                (query.isEmpty() || listOf(e.title, e.subtitle, e.kind, e.doctor, e.place)
                    .any { it.contains(query, ignoreCase = true) })
        }
        if (shown.isEmpty()) {
            content.addView(label(if (entries.isEmpty()) "Записей пока нет. Нажмите «+», чтобы добавить." else "Ничего не найдено",
                15f, Pal.DIM).apply { gravity = Gravity.CENTER; setPadding(0, dp(40), 0, 0) },
                LinearLayout.LayoutParams(MATCH, WRAP))
            return
        }
        val now = LocalDate.now()
        var lastMonth: Pair<Int, Int>? = null
        for (e in shown) {
            val d = e.date
            val month = d.year to d.monthValue
            if (month != lastMonth) {
                lastMonth = month
                val earlier = d.year * 12 + d.monthValue < now.year * 12 + now.monthValue
                val title = "${MONTHS[d.monthValue - 1]} ${d.year}"
                content.addView(label(if (earlier) "РАНЕЕ · $title" else title, 12f, Pal.DIM, bold = true).apply {
                    letterSpacing = 0.06f
                }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(20); bottomMargin = dp(10) })
            }
            content.addView(buildEntryCard(e), LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) })
        }
    }

    private fun buildCardPanel(): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(Pal.TASK_CARD, 18)
            setPadding(dp(16), dp(14), dp(16), dp(16))
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(label("МЕДДАННЫЕ", 12f, Pal.DIM, bold = true).apply { letterSpacing = 0.06f },
            LinearLayout.LayoutParams(WRAP, WRAP))
        head.addView(icon(R.drawable.ic_edit, Pal.DIM, box = 32, pad = 8) { editCard() })
        panel.addView(head)

        val policy = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        policy.addView(icon(R.drawable.ic_shield, Pal.GREEN, box = 40, pad = 9).apply {
            background = roundBg(ColorUtils.setAlphaComponent(Pal.GREEN, 40), 12)
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        val pt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        pt.addView(label("Полис ОМС", 12f, Pal.DIM))
        pt.addView(label(card.policy.ifBlank { "Не указан" }, 18f, Pal.TEXT, bold = true))
        policy.addView(pt, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(12) })
        if (card.policy.isNotBlank()) policy.addView(icon(R.drawable.ic_copy, Pal.DIM, box = 40, pad = 9) { copyPolicy() })
        panel.addView(policy, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })

        val stats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        stats.addView(statColumn("Кровь", listOf(card.blood.replace(" (", "(").ifBlank { "—" }), Pal.RED, 17f), LinearLayout.LayoutParams(0, WRAP, 1f))
        val hw = if (card.height.isBlank() && card.weight.isBlank()) "—" else "${card.height.ifBlank { "—" }} / ${card.weight.ifBlank { "—" }}"
        stats.addView(statColumn("Рост / Вес", listOf(hw), Pal.TEXT, 17f), LinearLayout.LayoutParams(0, WRAP, 1f))
        stats.addView(statColumn("Аллергия", card.allergyList.ifEmpty { listOf("—") }, Pal.AMBER, 13f),
            LinearLayout.LayoutParams(0, WRAP, 1.2f))
        panel.addView(stats, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(16) })
        return panel
    }

    private fun statColumn(title: String, lines: List<String>, color: Int, sp: Float): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(title, 12f, Pal.DIM))
            lines.forEach { addView(label(it, sp, color, bold = true), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) }) }
        }

    private fun buildFilters(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val options = listOf<Pair<String, MedType?>>(
            "Все" to null, "Врачи" to MedType.DOCTOR, "Анализы" to MedType.ANALYSIS, "Диагностика" to MedType.DIAGNOSTICS
        )
        for ((title, type) in options) {
            val on = filter == type
            row.addView(label(title, 14f, if (on) Color.WHITE else Pal.SEG_TEXT, bold = on).apply {
                background = roundBg(if (on) Pal.BLUE else Pal.TASK_CARD, 100)
                setPadding(dp(16), dp(9), dp(16), dp(9))
                isClickable = true
                setOnClickListener { filter = type; render() }
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
        }
        return android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    private fun buildEntryCard(e: MedicalEntryEntity): View {
        val type = MedType.of(e.type)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundBg(Pal.TASK_CARD, 16)
            foreground = ripple()
            setPadding(dp(14), dp(14), dp(14), dp(14))
            isClickable = true
            setOnClickListener { openEntry(e.id, type) }
            setOnLongClickListener { confirmDelete(e); true }
        }
        box.addView(icon(type.iconRes, type.color, box = 44, pad = 10).apply {
            background = roundBg(ColorUtils.setAlphaComponent(type.color, 40), 12)
        }, LinearLayout.LayoutParams(dp(44), dp(44)))

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(label(type.chipTitle, 12.5f, type.color, bold = true), LinearLayout.LayoutParams(0, WRAP, 1f))
        top.addView(label(DATE_FMT.format(e.date), 12.5f, Pal.DIM))
        body.addView(top)
        body.addView(label(e.title, 16f, Pal.TEXT, bold = true), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
        val bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        bottom.addView(label(e.subtitle, 13.5f, Pal.DIM).apply {
            setSingleLine(true); ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        val files = attachCounts[e.id] ?: 0
        if (files > 0) bottom.addView(label("📎 $files", 12.5f, Pal.LINK_BLUE, bold = true).apply {
            background = roundBg(Pal.TASK_CHIP_BG, 100)
            setPadding(dp(10), dp(3), dp(10), dp(3))
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(8) })
        body.addView(bottom, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(2) })
        box.addView(body, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(12) })
        return box
    }

    // ---------- Действия ----------

    private fun openEntry(id: String?, type: MedType) {
        startActivity(Intent(this, MedicalEntryActivity::class.java).apply {
            putExtra(MedicalEntryActivity.EXTRA_TYPE, type.key)
            if (id != null) putExtra(MedicalEntryActivity.EXTRA_ID, id)
        })
    }

    private fun pickType() {
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val sheet = PaperModal.bottomPanel(this, rows, heightFraction = 0.4f)
        rows.addView(label("Тип услуги", 24f, Pal.TEXT, bold = true).apply { setPadding(dp(24), dp(8), dp(24), dp(14)) })
        for (t in MedType.values()) {
            rows.addView(divider())
            rows.addView(label(t.menuTitle, 18f, Pal.TEXT).apply {
                setPadding(dp(24), dp(18), dp(24), dp(18))
                foreground = ripple()
                isClickable = true
                setOnClickListener { sheet.dismiss(); openEntry(null, t) }
            }, LinearLayout.LayoutParams(MATCH, WRAP))
        }
    }

    private fun confirmDelete(e: MedicalEntryEntity) {
        PaperModal.confirm(this, "Удалить запись?", "«${e.title}» и её поток будут удалены.", "Удалить", "Отмена", destructive = true) {
            uiScope.launch {
                MedStore.delete(this@MedicalActivity, e.id)
                entries = entries.filter { it.id != e.id }
                render()
            }
        }
    }

    private fun copyPolicy() {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("Полис ОМС", card.policy))
        paperToast("Номер полиса скопирован")
    }

    private fun editCard() = MedCardEditor.show(this, card) { updated ->
        uiScope.launch { MedStore.saveCard(this@MedicalActivity, updated); card = updated; render() }
    }

    private companion object {
        val MONTHS = listOf("ЯНВАРЬ", "ФЕВРАЛЬ", "МАРТ", "АПРЕЛЬ", "МАЙ", "ИЮНЬ", "ИЮЛЬ", "АВГУСТ", "СЕНТЯБРЬ", "ОКТЯБРЬ", "НОЯБРЬ", "ДЕКАБРЬ")
        val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    }
}
