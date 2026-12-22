package com.todomd

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.InputType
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

/**
 * Лист «Новый список» / «Изменить список»: превью иконки, название, папка на главном экране,
 * цвет фона (пресеты + свои цвета через «+») и выбор эмодзи по категориям.
 */
object ListEditor {

    data class Draft(
        val name: String,
        val icon: String,
        val color: Int,
        val folder: String
    )

    /** Черновик для нового списка: по умолчанию «Без папки». */
    fun newDraft(): Draft = Draft("", "🎉", Pal.LIST_BG_PRESETS[3], ListStore.NO_FOLDER)

    fun draftOf(list: CustomList) = Draft(list.name, list.icon, list.badgeColor(), list.folder)

    fun show(
        ctx: Context,
        initial: Draft,
        title: String = "Новый список",
        onDone: (Draft) -> Unit
    ) {
        val listStore = ListStore.get(ctx)
        var icon = initial.icon
        var color = initial.color
        var folder = initial.folder
        var categoryIdx = EmojiCatalog.categoryOf(icon)

        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(16), ctx.dp(4), ctx.dp(16), ctx.dp(12))
        }

        // ---------- Превью: круг с иконкой + название ----------
        val previewCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = ctx.roundBg(Pal.CARD, 20)
            setPadding(ctx.dp(18), ctx.dp(16), ctx.dp(18), ctx.dp(18))
        }
        val previewCircle = FrameLayout(ctx)
        fun renderPreview() = ListIcon.bind(previewCircle, icon, ListStore.iconBgFor(color), 32f)
        previewCard.addView(previewCircle, LinearLayout.LayoutParams(ctx.dp(78), ctx.dp(78)).apply {
            bottomMargin = ctx.dp(16)
        })

        val nameBox = FrameLayout(ctx).apply { background = ctx.roundBg(Pal.TAG_BG, 14) }
        val nameEdit = EditText(ctx).apply {
            setText(initial.name)
            hint = "Название списка"
            setTextColor(Pal.TEXT)
            setHintTextColor(Pal.SYNTAX)
            textSize = 19f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_DONE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = null
            setPadding(ctx.dp(44), 0, ctx.dp(44), 0)
        }
        nameBox.addView(nameEdit, FrameLayout.LayoutParams(MATCH, MATCH))
        val clearBtn = FrameLayout(ctx).apply {
            background = ctx.circleBg(Pal.SYNTAX)
            isClickable = true
            addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_close)
                setColorFilter(Pal.CARD)
            }, FrameLayout.LayoutParams(ctx.dp(12), ctx.dp(12), Gravity.CENTER))
            setOnClickListener { nameEdit.setText("") }
        }
        nameBox.addView(clearBtn, FrameLayout.LayoutParams(ctx.dp(22), ctx.dp(22), Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = ctx.dp(14)
        })
        fun syncClear() {
            clearBtn.visibility = if (nameEdit.text.isNullOrEmpty()) View.INVISIBLE else View.VISIBLE
        }
        nameEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = syncClear()
        })
        nameEdit.setOnEditorActionListener { v, _, _ -> ctx.hideKeyboard(v); v.clearFocus(); true }
        syncClear()
        previewCard.addView(nameBox, LinearLayout.LayoutParams(MATCH, ctx.dp(54)))
        content.addView(previewCard, LinearLayout.LayoutParams(MATCH, WRAP))

        // ---------- Папка на главном экране ----------
        content.addView(sectionLabel(ctx, "ПАПКА НА ГЛАВНОМ ЭКРАНЕ"))
        val folderCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = ctx.roundBg(Pal.CARD, 18)
            setPadding(ctx.dp(8), ctx.dp(8), ctx.dp(8), ctx.dp(8))
        }
        val folderOptions = listOf(ListStore.NO_FOLDER) + listStore.getFolders()
        val folderRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        fun renderFolders() {
            folderRow.removeAllViews()
            folderOptions.forEachIndexed { i, f ->
                val active = f == folder
                val chip = ctx.label(if (f == ListStore.NO_FOLDER) "Без папки" else f, 15f,
                    if (active) Pal.SEG_ACTIVE_TEXT else Pal.DIM, bold = active).apply {
                    gravity = Gravity.CENTER
                    setSingleLine(true)
                    minWidth = ctx.dp(76)
                    setPadding(ctx.dp(18), 0, ctx.dp(18), 0)
                    background = if (active) ctx.roundStrokeBg(Pal.SEG_ACTIVE_BG, Pal.LINK_BLUE, 1.5f, 100)
                    else ctx.roundBg(Pal.TAG_BG, 100)
                    setOnClickListener {
                        folder = f
                        renderFolders()
                    }
                }
                val lp = LinearLayout.LayoutParams(WRAP, ctx.dp(38))
                if (i > 0) lp.marginStart = ctx.dp(8)
                folderRow.addView(chip, lp)
            }
        }
        renderFolders()
        // Папки прокручиваются вбок, текст чипсов не переносится
        folderCard.addView(HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(folderRow)
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        content.addView(folderCard, LinearLayout.LayoutParams(MATCH, WRAP))

        // ---------- Цвет фона ----------
        content.addView(ctx.label("Выберите фон", 14f, Pal.DIM).apply {
            gravity = Gravity.CENTER
            setPadding(0, ctx.dp(12), 0, ctx.dp(8))
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        val colorRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ctx.roundBg(Pal.CARD, 20)
            setPadding(ctx.dp(10), ctx.dp(12), ctx.dp(10), ctx.dp(12))
        }
        lateinit var renderColors: () -> Unit
        renderColors = {
            colorRow.removeAllViews()
            val palette = listStore.getPalette()
            palette.forEachIndexed { i, c ->
                val active = (c and 0xFFFFFF) == (color and 0xFFFFFF)
                val cell = FrameLayout(ctx).apply {
                    addView(swatch(ctx, c, active), FrameLayout.LayoutParams(ctx.dp(40), ctx.dp(40), Gravity.CENTER))
                    setOnClickListener {
                        color = c
                        renderColors()
                        renderPreview()
                    }
                }
                colorRow.addView(cell, LinearLayout.LayoutParams(0, ctx.dp(44), 1f))
            }
            val plus = FrameLayout(ctx).apply {
                addView(ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_add)
                    setColorFilter(Pal.DIM)
                }, FrameLayout.LayoutParams(ctx.dp(24), ctx.dp(24), Gravity.CENTER))
                background = ctx.ripple()
                setOnClickListener {
                    ColorEditor.show(ctx, color, icon) { picked ->
                        // Свой цвет занимает место выбранного кружка (или последнего), в ряду всегда 6 цветов
                        val current = listStore.getPalette()
                        val slot = current.indexOfFirst { (it and 0xFFFFFF) == (color and 0xFFFFFF) }
                            .takeIf { it >= 0 } ?: current.lastIndex
                        listStore.setPaletteSlot(slot, picked)
                        color = picked
                        renderColors()
                        renderPreview()
                    }
                }
            }
            colorRow.addView(plus, LinearLayout.LayoutParams(0, ctx.dp(44), 1f))
        }
        renderColors()
        content.addView(colorRow, LinearLayout.LayoutParams(MATCH, WRAP))

        // ---------- Иконка списка ----------
        content.addView(sectionLabel(ctx, "ИКОНКА СПИСКА"))
        val iconCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = ctx.roundBg(Pal.CARD, 20)
            setPadding(ctx.dp(10), ctx.dp(10), ctx.dp(6), ctx.dp(8))
        }
        val catRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val catTitle = ctx.label("", 15f, Pal.TEXT, bold = true).apply {
            setPadding(ctx.dp(10), ctx.dp(14), 0, ctx.dp(10))
        }
        val grid = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(4), 0, ctx.dp(14), ctx.dp(6))
        }
        val gridScroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            scrollBarStyle = View.SCROLLBARS_INSIDE_INSET
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                verticalScrollbarThumbDrawable = ctx.roundBg(Pal.BLUE, 2)
                verticalScrollbarTrackDrawable = null
            }
            addView(grid)
        }

        lateinit var renderCategories: () -> Unit
        lateinit var renderGrid: () -> Unit
        renderCategories = {
            catRow.removeAllViews()
            EmojiCatalog.CATEGORIES.forEachIndexed { i, cat ->
                val active = i == categoryIdx
                catRow.addView(TextView(ctx).apply {
                    text = cat.icon
                    textSize = 17f
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    background = if (active) ctx.ringCircleBg(Pal.LINK_BLUE, 1.5f, Pal.SEG_ACTIVE_BG)
                    else ctx.circleBg(Pal.TAG_BG)
                    setOnClickListener {
                        categoryIdx = i
                        renderCategories()
                        renderGrid()
                        gridScroll.scrollTo(0, 0)
                    }
                }, LinearLayout.LayoutParams(ctx.dp(38), ctx.dp(38)).apply { marginEnd = ctx.dp(7) })
            }
            catTitle.text = EmojiCatalog.CATEGORIES[categoryIdx].title
        }
        renderGrid = {
            grid.removeAllViews()
            val emojis = EmojiCatalog.CATEGORIES[categoryIdx].emojis
            val cols = 6
            emojis.chunked(cols).forEach { rowItems ->
                val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                for (k in 0 until cols) {
                    val cell = FrameLayout(ctx)
                    val em = rowItems.getOrNull(k)
                    if (em != null) {
                        val active = em == icon
                        cell.addView(TextView(ctx).apply {
                            text = em
                            textSize = 19f
                            gravity = Gravity.CENTER
                            includeFontPadding = false
                            background = if (active) ctx.ringCircleBg(Pal.LINK_BLUE, 2f, Pal.SEG_ACTIVE_BG)
                            else ctx.circleBg(Pal.TAG_BG)
                            setOnClickListener {
                                icon = em
                                renderPreview()
                                renderGrid()
                            }
                        }, FrameLayout.LayoutParams(ctx.dp(if (active) 48 else 42), ctx.dp(if (active) 48 else 42), Gravity.CENTER))
                    }
                    row.addView(cell, LinearLayout.LayoutParams(0, ctx.dp(58), 1f))
                }
                grid.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
            }
        }
        renderCategories()
        renderGrid()
        renderPreview()

        iconCard.addView(HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            addView(catRow)
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        iconCard.addView(catTitle, LinearLayout.LayoutParams(MATCH, WRAP))
        iconCard.addView(gridScroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        content.addView(iconCard, LinearLayout.LayoutParams(MATCH, 0, 1f).apply {
            height = 0
        })
        iconCard.minimumHeight = ctx.dp(220)

        PaperModal.sheet(ctx, title, content) {
            val name = nameEdit.text.toString().trim()
            if (name.isEmpty()) {
                ctx.paperToast("Введите название списка")
                false
            } else {
                ctx.hideKeyboard(nameEdit)
                onDone(Draft(name, icon, color, folder))
                true
            }
        }
    }

    private fun sectionLabel(ctx: Context, text: String): TextView =
        ctx.label(text, 13.5f, Pal.DIM, bold = true).apply {
            letterSpacing = 0.02f
            setPadding(ctx.dp(4), ctx.dp(16), 0, ctx.dp(8))
        }

    /** Кружок цвета с лёгким градиентом; выбранный отмечен белой галочкой внутри, без внешнего кольца. */
    private fun swatch(ctx: Context, color: Int, active: Boolean): FrameLayout =
        FrameLayout(ctx).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(lighten(color, 0.22f), color)
            ).apply { shape = GradientDrawable.OVAL }
            if (active) {
                addView(ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_check_bold)
                    setColorFilter(Color.WHITE)
                }, FrameLayout.LayoutParams(ctx.dp(18), ctx.dp(18), Gravity.CENTER))
            }
        }

    fun lighten(color: Int, amount: Float): Int {
        fun ch(c: Int) = (c + (255 - c) * amount).toInt().coerceIn(0, 255)
        return Color.rgb(ch(Color.red(color)), ch(Color.green(color)), ch(Color.blue(color)))
    }
}
