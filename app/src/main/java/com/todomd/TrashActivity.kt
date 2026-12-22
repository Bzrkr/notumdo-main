package com.todomd

import android.app.Activity
import android.graphics.Color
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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.todomd.data.TrashRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * «Корзина»: удалённые задачи хранятся 30 дней.
 * Карточка задачи показывает дату удаления и сколько дней осталось; «Вернуть» восстанавливает в исходный список.
 */
class TrashActivity : Activity() {
    private lateinit var store: Store
    private lateinit var listStore: ListStore
    private lateinit var listContainer: LinearLayout
    private lateinit var countLabel: TextView
    private lateinit var restoreAllCount: TextView
    private lateinit var restoreAllBtn: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var contentCol: LinearLayout

    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var loadJob: Job? = null
    private var allRows: List<TrashRow> = emptyList()

    companion object {
        private val RU: Locale = Locale.forLanguageTag("ru")
        private val DELETED_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", RU)
        private val WARN_BG = Color.parseColor("#3A2F1F")
        private val WARN_TEXT = Color.parseColor("#E3B56E")
        private val DAYS_TEXT = Color.parseColor("#F0A93B")
        private const val DAY_MS = 24L * 60 * 60 * 1000
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store.get(this)
        listStore = ListStore.get(this)
        setupSystemBars()

        contentCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }

        // Шапка: «Корзина» + подзаголовок, справа круглая кнопка очистки
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), 0, dp(14))
        }
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(label("Корзина", 28f, Pal.TEXT, bold = true).apply { letterSpacing = -0.02f })
        titleCol.addView(label("Удалённые задачи хранятся ${Store.TRASH_RETENTION_DAYS} дней", 13.5f, Pal.DIM).apply {
            setPadding(0, dp(2), 0, 0)
        })
        headerRow.addView(titleCol, LinearLayout.LayoutParams(0, WRAP, 1f))
        val emptyBtn = FrameLayout(this).apply {
            background = circleBg(Pal.CHIP_BG)
            foreground = ripple()
            isClickable = true
            setOnClickListener { confirmEmpty() }
            addView(ImageView(this@TrashActivity).apply {
                setImageResource(R.drawable.ic_trash_line)
                setColorFilter(Pal.TEXT)
            }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        }
        headerRow.addView(emptyBtn, LinearLayout.LayoutParams(dp(44), dp(44)))
        contentCol.addView(headerRow)

        // Инфо-карточка «Автоматическое удаление»
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(Pal.CARD, 16)
            setPadding(dp(12), dp(12), dp(14), dp(12))
        }
        val infoIcon = FrameLayout(this).apply { background = roundBg(Pal.BLUE_ICON_BG, 10) }
        infoIcon.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_clock_line)
            setColorFilter(Pal.TIME_CHIP_TEXT)
        }, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        info.addView(infoIcon, LinearLayout.LayoutParams(dp(36), dp(36)))
        val infoText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        infoText.addView(label("Автоматическое удаление", 15f, Pal.TEXT, bold = true))
        infoText.addView(label("По истечении ${Store.TRASH_RETENTION_DAYS} дней задача удаляется навсегда.", 12.5f, Pal.DIM).apply {
            setPadding(0, dp(2), 0, 0)
        })
        info.addView(infoText, LinearLayout.LayoutParams(0, WRAP, 1f))
        contentCol.addView(info, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(14) })

        // Поиск
        val searchBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(Pal.CARD, 14)
            setPadding(dp(12), 0, dp(10), 0)
        }
        searchBox.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_search)
            setColorFilter(Pal.DIM)
        }, LinearLayout.LayoutParams(dp(20), dp(20)))
        searchInput = EditText(this).apply {
            hint = "Поиск удалённых задач"
            setTextColor(Pal.TEXT)
            setHintTextColor(Pal.DIM)
            textSize = 15f
            background = null
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(10), 0, dp(4), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    renderRows()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
            setOnEditorActionListener { v, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    hideKeyboard(v); true
                } else false
            }
        }
        searchBox.addView(searchInput, LinearLayout.LayoutParams(0, MATCH, 1f))
        contentCol.addView(searchBox, LinearLayout.LayoutParams(MATCH, dp(46)).apply { bottomMargin = dp(18) })

        // Секция «Удалённые»
        val sectionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), dp(10))
        }
        sectionRow.addView(label("Удалённые", 17f, Pal.TEXT, bold = true), LinearLayout.LayoutParams(0, WRAP, 1f))
        countLabel = label("", 12.5f, Pal.DIM)
        sectionRow.addView(countLabel)
        contentCol.addView(sectionRow)

        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contentCol.addView(listContainer, LinearLayout.LayoutParams(MATCH, WRAP))

        contentCol.addView(label("Восстановление вернёт задачу в исходный список.", 12.5f, Pal.DIM).apply {
            setPadding(dp(4), dp(6), dp(4), dp(12))
        })

        // «Восстановить все»
        restoreAllBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(Pal.CARD, 16)
            foreground = ripple()
            isClickable = true
            setPadding(dp(14), 0, dp(16), 0)
            setOnClickListener { confirmRestoreAll() }
        }
        restoreAllBtn.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_restore)
            setColorFilter(Pal.TEXT)
        }, LinearLayout.LayoutParams(dp(22), dp(22)))
        restoreAllBtn.addView(label("Восстановить все", 16f, Pal.TEXT, bold = true).apply {
            setPadding(dp(10), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        restoreAllCount = label("0", 14f, Pal.LINK_BLUE, bold = true)
        restoreAllBtn.addView(restoreAllCount)
        contentCol.addView(restoreAllBtn, LinearLayout.LayoutParams(MATCH, dp(54)).apply { bottomMargin = dp(12) })

        contentCol.addView(label("Корзина очищается автоматически по сроку хранения.", 12.5f, Pal.DIM).apply {
            setPadding(dp(4), 0, dp(4), 0)
        })

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(Pal.BG)
            addView(contentCol, FrameLayout.LayoutParams(MATCH, WRAP))
        }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            contentCol.setPadding(dp(16) + bars.left, dp(8) + bars.top, dp(16) + bars.right, dp(24) + bars.bottom)
            insets
        }
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    override fun onDestroy() {
        super.onDestroy()
        uiScope.cancel()
    }

    private fun reload() {
        loadJob?.cancel()
        loadJob = uiScope.launch {
            allRows = store.trashRows()
            renderRows()
        }
    }

    private fun renderRows() {
        val q = searchInput.text?.toString()?.trim().orEmpty()
        val rows = if (q.isEmpty()) allRows else allRows.filter {
            it.title.contains(q, ignoreCase = true) || it.note.contains(q, ignoreCase = true)
        }
        countLabel.text = Fmt.pluralTasks(allRows.size)
        restoreAllCount.text = allRows.size.toString()
        restoreAllBtn.visibility = if (allRows.isEmpty()) View.GONE else View.VISIBLE

        listContainer.removeAllViews()
        if (rows.isEmpty()) {
            listContainer.addView(label(if (q.isEmpty()) "Корзина пуста" else "Ничего не найдено", 14.5f, Pal.DIM).apply {
                gravity = Gravity.CENTER
                background = roundBg(Pal.CARD, 16)
                setPadding(dp(16), dp(26), dp(16), dp(26))
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) })
            return
        }
        val lists = listStore.getListsById()
        val now = System.currentTimeMillis()
        for (row in rows) {
            listContainer.addView(buildCard(row, lists[row.listId], now), LinearLayout.LayoutParams(MATCH, WRAP).apply {
                bottomMargin = dp(10)
            })
        }
    }

    private fun buildCard(row: TrashRow, list: CustomList?, now: Long): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundBg(Pal.CARD, 18)
            foreground = ripple()
            isClickable = true
            setPadding(dp(12), dp(14), dp(14), dp(12))
            setOnClickListener { askAction(row) }
        }

        // Иконка списка
        card.addView(ListIcon.create(this, list, 38, 17f))

        // Центр: название, подзаголовок, плашка «Удалено …»
        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
        }
        center.addView(label(row.title.ifBlank { "Без названия" }, 16f, Pal.TEXT, bold = true).apply {
            maxLines = 1; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
        })
        val preview = store.previewLine(row.note, row.stepsRaw)
        val subtitle = listOfNotNull(preview.takeIf { it.isNotBlank() }, list?.name ?: "Входящие").joinToString(" · ")
        center.addView(label(subtitle, 13f, Pal.DIM).apply {
            maxLines = 1; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, dp(8))
        })
        val deletedDate = Instant.ofEpochMilli(row.updatedAt).atZone(ZoneId.systemDefault()).toLocalDate()
        center.addView(label("Удалено ${DELETED_FMT.format(deletedDate)}", 12f, WARN_TEXT).apply {
            background = roundBg(WARN_BG, 100)
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }, LinearLayout.LayoutParams(WRAP, WRAP))
        card.addView(center, LinearLayout.LayoutParams(0, WRAP, 1f))

        // Справа: «N дн. до удаления» и «Вернуть»
        val daysPassed = ChronoUnit.DAYS.between(deletedDate, LocalDate.now()).toInt().coerceAtLeast(0)
        val daysLeft = (Store.TRASH_RETENTION_DAYS - daysPassed).coerceAtLeast(0)
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        right.addView(label("$daysLeft дн.", 14f, DAYS_TEXT, bold = true).apply { gravity = Gravity.END })
        right.addView(label("до удаления", 11.5f, Pal.DIM).apply { gravity = Gravity.END })
        val restore = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            background = ripple()
            setPadding(dp(4), dp(8), dp(2), 0)
            setOnClickListener { restoreOne(row) }
        }
        restore.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_add)
            setColorFilter(Pal.LINK_BLUE)
        }, LinearLayout.LayoutParams(dp(22), dp(22)))
        restore.addView(label("Вернуть", 12f, Pal.LINK_BLUE).apply { typeface = Pal.FONT_MEDIUM })
        right.addView(restore, LinearLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.END })
        card.addView(right, LinearLayout.LayoutParams(WRAP, WRAP))

        return card
    }

    private fun restoreOne(row: TrashRow) {
        uiScope.launch {
            withContext(Dispatchers.IO) { store.untrash(row.id) }
            paperToast("Задача «${row.title}» восстановлена")
            reload()
        }
    }

    private fun askAction(row: TrashRow) {
        PaperModal.actions(
            ctx = this,
            title = row.title,
            items = listOf("Восстановить", "Удалить навсегда")
        ) { which ->
            if (which == 0) restoreOne(row) else {
                uiScope.launch {
                    withContext(Dispatchers.IO) { store.deleteForever(row.id) }
                    reload()
                }
            }
        }
    }

    private fun confirmRestoreAll() {
        val ids = allRows.map { it.id }
        if (ids.isEmpty()) return
        PaperModal.confirm(
            ctx = this,
            title = "Восстановить все задачи?",
            message = "${Fmt.pluralTasks(ids.size)} вернутся в исходные списки.",
            confirmText = "Восстановить",
            destructive = false
        ) {
            uiScope.launch {
                withContext(Dispatchers.IO) { ids.forEach { store.untrash(it) } }
                reload()
            }
        }
    }

    private fun confirmEmpty() {
        if (allRows.isEmpty()) {
            paperToast("Корзина уже пуста")
            return
        }
        PaperModal.confirm(
            ctx = this,
            title = "Очистить корзину?",
            message = "Файлы будут удалены без возможности восстановления."
        ) {
            uiScope.launch {
                withContext(Dispatchers.IO) { store.emptyTrash() }
                reload()
            }
        }
    }
}
