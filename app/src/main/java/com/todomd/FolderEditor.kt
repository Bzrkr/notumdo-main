package com.todomd

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.InputType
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

/**
 * «Новая папка» ([folderName] == null) и «Настроить папку»: название, цвет (5 кружков + «+»),
 * выбранные списки и удаление папки. Изменения применяются по «Создать»/«Сохранить».
 */
object FolderEditor {

    fun show(ctx: Context, folderName: String?, onChanged: () -> Unit) {
        val listStore = ListStore.get(ctx)
        val isNew = folderName == null
        var color = if (folderName != null) listStore.getFolderColor(folderName) else listStore.getFolderPalette().first()
        val selected = LinkedHashSet<String>()
        if (folderName != null) selected.addAll(listStore.folderListIds(folderName))
        var dialog: Dialog? = null
        var doneView: TextView? = null

        val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(16), 0, ctx.dp(16), ctx.dp(16))
        }

        // ---------- Название ----------
        body.addView(sectionLabel(ctx, "Название папки", top = 4))
        val nameBox = FrameLayout(ctx).apply { background = ctx.roundBg(Pal.CARD, 16) }
        val nameEdit = EditText(ctx).apply {
            setText(folderName.orEmpty())
            hint = "Например: Учёба или Покупки"
            setTextColor(Pal.TEXT)
            setHintTextColor(Pal.SYNTAX)
            textSize = 17f
            gravity = Gravity.CENTER_VERTICAL
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_DONE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = null
            setPadding(ctx.dp(18), 0, ctx.dp(48), 0)
        }
        nameBox.addView(nameEdit, FrameLayout.LayoutParams(MATCH, MATCH))
        val clearBtn = FrameLayout(ctx).apply {
            background = ctx.circleBg(Pal.TAG_BG)
            isClickable = true
            addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_close)
                setColorFilter(Pal.DIM)
            }, FrameLayout.LayoutParams(ctx.dp(11), ctx.dp(11), Gravity.CENTER))
            setOnClickListener { nameEdit.setText("") }
        }
        nameBox.addView(clearBtn, FrameLayout.LayoutParams(ctx.dp(22), ctx.dp(22), Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = ctx.dp(16)
        })
        body.addView(nameBox, LinearLayout.LayoutParams(MATCH, ctx.dp(58)))

        fun syncName() {
            val has = !nameEdit.text.isNullOrBlank()
            clearBtn.visibility = if (nameEdit.text.isNullOrEmpty()) View.INVISIBLE else View.VISIBLE
            doneView?.setTextColor(if (has) Pal.LINK_BLUE else Pal.SYNTAX)
        }
        nameEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = syncName()
        })
        nameEdit.setOnEditorActionListener { v, _, _ -> ctx.hideKeyboard(v); v.clearFocus(); true }

        // ---------- Цвет ----------
        body.addView(sectionLabel(ctx, "Цвет папки"))
        val colorRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ctx.roundBg(Pal.CARD, 18)
            setPadding(ctx.dp(8), ctx.dp(12), ctx.dp(8), ctx.dp(12))
        }
        lateinit var renderColors: () -> Unit
        renderColors = {
            colorRow.removeAllViews()
            for (c in listStore.getFolderPalette()) {
                val active = (c and 0xFFFFFF) == (color and 0xFFFFFF)
                val cell = FrameLayout(ctx).apply {
                    val ring = FrameLayout(ctx).apply {
                        if (active) background = ctx.ringCircleBg(Pal.LINK_BLUE, 2f)
                        addView(View(ctx).apply { background = ctx.circleBg(c) },
                            FrameLayout.LayoutParams(ctx.dp(34), ctx.dp(34), Gravity.CENTER))
                    }
                    addView(ring, FrameLayout.LayoutParams(ctx.dp(44), ctx.dp(44), Gravity.CENTER))
                    setOnClickListener {
                        color = c
                        renderColors()
                    }
                }
                colorRow.addView(cell, LinearLayout.LayoutParams(0, ctx.dp(46), 1f))
            }
            val plus = FrameLayout(ctx).apply {
                val circle = FrameLayout(ctx).apply {
                    background = ctx.ringCircleBg(Pal.NAV_STROKE, 1f, Pal.TAG_BG)
                    addView(ImageView(ctx).apply {
                        setImageResource(R.drawable.ic_add)
                        setColorFilter(Pal.LINK_BLUE)
                    }, FrameLayout.LayoutParams(ctx.dp(20), ctx.dp(20), Gravity.CENTER))
                }
                addView(circle, FrameLayout.LayoutParams(ctx.dp(36), ctx.dp(36), Gravity.CENTER))
                setOnClickListener {
                    val previewName = nameEdit.text.toString().trim().ifEmpty { folderName ?: "Папка" }
                    ColorEditor.showForFolder(ctx, color, previewName, listStore.getFolders()) { picked ->
                        // Свой цвет встаёт на место выбранного кружка (или последнего): в панели всегда 5 цветов
                        val palette = listStore.getFolderPalette()
                        val slot = palette.indexOfFirst { (it and 0xFFFFFF) == (color and 0xFFFFFF) }
                            .takeIf { it >= 0 } ?: palette.lastIndex
                        listStore.setFolderPaletteSlot(slot, picked)
                        color = picked
                        renderColors()
                    }
                }
            }
            colorRow.addView(plus, LinearLayout.LayoutParams(0, ctx.dp(46), 1f))
        }
        renderColors()
        body.addView(colorRow, LinearLayout.LayoutParams(MATCH, WRAP))

        // ---------- Выбранные списки ----------
        body.addView(sectionLabel(ctx, "Выбранные списки"))
        val listsCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = ctx.roundBg(Pal.CARD, 18)
        }
        lateinit var renderLists: () -> Unit
        renderLists = {
            listsCard.removeAllViews()
            val addRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ctx.dp(18), 0, ctx.dp(16), 0)
                isClickable = true
                foreground = ctx.ripple()
                addView(FrameLayout(ctx).apply {
                    background = ctx.circleBg(Pal.LINK_BLUE)
                    addView(ImageView(ctx).apply {
                        setImageResource(R.drawable.ic_add)
                        setColorFilter(Color.WHITE)
                    }, FrameLayout.LayoutParams(ctx.dp(18), ctx.dp(18), Gravity.CENTER))
                }, LinearLayout.LayoutParams(ctx.dp(30), ctx.dp(30)))
                addView(ctx.label("Добавить списки", 17f, Pal.LINK_BLUE, bold = true),
                    LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ctx.dp(14) })
                setOnClickListener {
                    ListPicker.show(ctx, selected) { picked ->
                        selected.clear()
                        selected.addAll(picked)
                        renderLists()
                    }
                }
            }
            listsCard.addView(addRow, LinearLayout.LayoutParams(MATCH, ctx.dp(62)))
            val byId = listStore.getListsById()
            for (id in selected.toList()) {
                val list = byId[id] ?: continue
                listsCard.addView(View(ctx).apply { setBackgroundColor(Pal.DIVIDER) },
                    LinearLayout.LayoutParams(MATCH, 1).apply { marginStart = ctx.dp(18); marginEnd = ctx.dp(18) })
                listsCard.addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(ctx.dp(18), 0, ctx.dp(8), 0)
                    addView(ListIcon.create(ctx, list, 36, 17f))
                    addView(ctx.label(list.name, 16.5f, Pal.TEXT).apply { setSingleLine(true) },
                        LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ctx.dp(12) })
                    addView(ctx.icon(R.drawable.ic_close, Pal.DIM, box = 44, pad = 13) {
                        selected.remove(id)
                        renderLists()
                    })
                }, LinearLayout.LayoutParams(MATCH, ctx.dp(62)))
            }
        }
        renderLists()
        body.addView(listsCard, LinearLayout.LayoutParams(MATCH, WRAP))
        body.addView(ctx.label("Выберите списки, которые будут отображаться\nпри переключении на эту папку.", 13.5f, Pal.DIM).apply {
            setLineSpacing(0f, 1.2f)
            setPadding(ctx.dp(6), ctx.dp(10), ctx.dp(6), 0)
        })

        root.addView(ScrollView(ctx).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(body)
        }, LinearLayout.LayoutParams(MATCH, 0, 1f))

        // ---------- Удалить папку ----------
        if (folderName != null) {
            root.addView(ctx.label("Удалить папку", 17f, Pal.RED, bold = true).apply {
                gravity = Gravity.CENTER
                background = ctx.roundBg(Pal.DANGER_BG, 16)
                foreground = ctx.ripple()
                isClickable = true
                setOnClickListener {
                    PaperModal.confirm(
                        ctx,
                        "Удалить папку «$folderName»?",
                        "Списки из папки сохранятся и будут видны во вкладке «Все».",
                        confirmText = "Удалить"
                    ) {
                        listStore.deleteFolder(folderName)
                        dialog?.dismiss()
                        ctx.paperToast("Папка «$folderName» удалена")
                        onChanged()
                    }
                }
            }, LinearLayout.LayoutParams(MATCH, ctx.dp(56)).apply {
                leftMargin = ctx.dp(16); rightMargin = ctx.dp(16); bottomMargin = ctx.dp(12)
            })
        }

        dialog = PaperModal.sheet(
            ctx,
            title = if (isNew) "Новая папка" else "Настроить папку",
            contentView = root,
            doneText = if (isNew) "Создать" else "Сохранить",
            onDoneView = { doneView = it }
        ) {
            val name = nameEdit.text.toString().trim()
            if (name.isEmpty()) return@sheet false
            if (name.equals(ListStore.FOLDER_ALL, true)) {
                ctx.paperToast("Это название занято вкладкой «Все»")
                return@sheet false
            }
            val ok = if (folderName == null) listStore.addFolder(name) else listStore.renameFolder(folderName, name)
            if (!ok) {
                ctx.paperToast("Папка «$name» уже есть")
                return@sheet false
            }
            listStore.setFolderColor(name, color)
            listStore.setFolderLists(name, selected)
            ctx.hideKeyboard(nameEdit)
            ctx.paperToast(if (folderName == null) "Папка «$name» создана" else "Папка сохранена")
            onChanged()
            true
        }
        syncName()
        if (isNew) {
            nameEdit.requestFocus()
            dialog?.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN)
        }
    }

    private fun sectionLabel(ctx: Context, text: String, top: Int = 20): TextView =
        ctx.label(text, 15f, Pal.LINK_BLUE, bold = true).apply {
            setPadding(ctx.dp(4), ctx.dp(top), 0, ctx.dp(10))
        }
}
