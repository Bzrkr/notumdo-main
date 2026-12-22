package com.todomd

import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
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
 * «Добавить списки»: поиск, карточка «Мои списки» с чекбоксами, превью задач и счётчиком.
 * «Готово (N)» показывает количество выбранных списков.
 */
object ListPicker {

    private class Row(val list: CustomList, var subtitle: String = "", var count: Int = 0)

    fun show(ctx: Context, initiallySelected: Set<String>, onDone: (Set<String>) -> Unit) {
        val listStore = ListStore.get(ctx)
        val rows = listStore.getLists().map { Row(it) }
        val selected = LinkedHashSet(initiallySelected.filter { id -> rows.any { it.list.id == id } })
        var query = ""
        var doneView: TextView? = null
        val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(16), ctx.dp(6), ctx.dp(16), ctx.dp(20))
        }

        // Поиск
        val searchBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ctx.roundBg(Pal.CARD, 14)
            setPadding(ctx.dp(12), 0, ctx.dp(12), 0)
        }
        searchBox.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_search)
            setColorFilter(Pal.DIM)
        }, LinearLayout.LayoutParams(ctx.dp(20), ctx.dp(20)))
        val searchEdit = EditText(ctx).apply {
            hint = "Поиск списков"
            setTextColor(Pal.TEXT)
            setHintTextColor(Pal.SYNTAX)
            textSize = 16f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            background = null
            setPadding(ctx.dp(10), 0, 0, 0)
        }
        searchBox.addView(searchEdit, LinearLayout.LayoutParams(0, MATCH, 1f))
        body.addView(searchBox, LinearLayout.LayoutParams(MATCH, ctx.dp(44)))

        body.addView(ctx.label("Мои списки", 15f, Pal.LINK_BLUE, bold = true).apply {
            setPadding(ctx.dp(4), ctx.dp(18), 0, ctx.dp(10))
        })
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = ctx.roundBg(Pal.CARD, 18)
        }
        body.addView(card, LinearLayout.LayoutParams(MATCH, WRAP))
        val emptyLabel = ctx.label("Ничего не найдено", 14.5f, Pal.DIM).apply {
            gravity = Gravity.CENTER
            setPadding(0, ctx.dp(22), 0, ctx.dp(22))
        }
        body.addView(ctx.label("Один и тот же список можно добавить сразу\nв несколько разных папок.", 13f, Pal.DIM).apply {
            setLineSpacing(0f, 1.2f)
            setPadding(ctx.dp(6), ctx.dp(12), ctx.dp(6), 0)
        })

        fun updateDone() {
            doneView?.text = "Готово (${selected.size})"
        }

        fun checkbox(on: Boolean): View = FrameLayout(ctx).apply {
            background = if (on) ctx.roundBg(Pal.LINK_BLUE, 7)
            else ctx.roundStrokeBg(Color.TRANSPARENT, Pal.SYNTAX, 1.6f, 7)
            if (on) addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_check_bold)
                setColorFilter(Color.WHITE)
            }, FrameLayout.LayoutParams(ctx.dp(15), ctx.dp(15), Gravity.CENTER))
        }

        lateinit var render: () -> Unit
        render = {
            card.removeAllViews()
            val q = query.trim().lowercase()
            val visible = if (q.isEmpty()) rows else rows.filter {
                it.list.name.lowercase().contains(q) || it.subtitle.lowercase().contains(q)
            }
            if (visible.isEmpty()) card.addView(emptyLabel)
            visible.forEachIndexed { i, r ->
                if (i > 0) card.addView(View(ctx).apply { setBackgroundColor(Pal.DIVIDER) },
                    LinearLayout.LayoutParams(MATCH, 1).apply { marginStart = ctx.dp(54); marginEnd = ctx.dp(16) })
                val on = r.list.id in selected
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(ctx.dp(16), ctx.dp(10), ctx.dp(16), ctx.dp(10))
                    isClickable = true
                    background = ctx.ripple()
                    setOnClickListener {
                        if (!selected.remove(r.list.id)) selected.add(r.list.id)
                        updateDone()
                        render()
                    }
                }
                row.addView(checkbox(on), LinearLayout.LayoutParams(ctx.dp(24), ctx.dp(24)))
                val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                texts.addView(ctx.label(r.list.name, 17f, Pal.TEXT).apply {
                    setSingleLine(true)
                    ellipsize = TextUtils.TruncateAt.END
                })
                if (r.subtitle.isNotEmpty()) {
                    texts.addView(ctx.label(r.subtitle, 13.5f, Pal.DIM).apply {
                        setSingleLine(true)
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, ctx.dp(2), 0, 0)
                    })
                }
                row.addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f).apply {
                    marginStart = ctx.dp(14); marginEnd = ctx.dp(10)
                })
                row.addView(ctx.label(if (r.count > 999) "999+" else r.count.toString(), 13f, Pal.TAG_TEXT, bold = true).apply {
                    gravity = Gravity.CENTER
                    minWidth = ctx.dp(28)
                    background = ctx.roundBg(Pal.TAG_BG, 100)
                    setPadding(ctx.dp(8), 0, ctx.dp(8), 0)
                }, LinearLayout.LayoutParams(WRAP, ctx.dp(22)))
                card.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { height = WRAP })
                row.minimumHeight = ctx.dp(64)
            }
        }

        searchEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString().orEmpty()
                render()
            }
        })
        render()

        val dialog = PaperModal.sheet(
            ctx,
            title = "Добавить списки",
            contentView = ScrollView(ctx).apply {
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(body)
            },
            onDoneView = { doneView = it },
            backHeader = true
        ) {
            ctx.hideKeyboard(searchEdit)
            onDone(selected.toSet())
            true
        }
        updateDone()
        dialog.setOnDismissListener { scope.cancel() }

        // Превью задач и счётчики — из активных задач
        scope.launch {
            val items = runCatching { Store.get(ctx).plannedListItems() }.getOrDefault(emptyList())
            val byList = items.groupBy { it.listId }
            for (r in rows) {
                val tasks = byList[r.list.id].orEmpty()
                r.count = tasks.size
                r.subtitle = tasks.take(3).joinToString(" · ") { it.title.trim() }
            }
            render()
        }
    }
}
