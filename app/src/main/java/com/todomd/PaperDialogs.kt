package com.todomd

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.DialogInterface
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.time.LocalDate
import java.time.LocalTime

object PaperModal {

    fun confirm(
        ctx: Context,
        title: String,
        message: String,
        confirmText: String = "Очистить",
        cancelText: String = "Отмена",
        destructive: Boolean = true,
        onConfirm: () -> Unit
    ) {
        val msgView = ctx.label(message, 14.5f, Pal.DIM).apply {
            setLineSpacing(0f, 1.25f)
            setPadding(ctx.dp(20), ctx.dp(4), ctx.dp(20), ctx.dp(18))
        }
        buildDialog(
            ctx = ctx,
            title = title,
            body = msgView,
            positiveText = confirmText,
            negativeText = cancelText,
            positiveColor = if (destructive) Pal.ACCENT_COLOR else Pal.TEXT,
            onPositive = onConfirm
        ).show()
    }

    fun actions(
        ctx: Context,
        title: String,
        items: List<String>,
        cancelText: String = "Отмена",
        onCancel: (() -> Unit)? = null,
        onSelect: (Int) -> Unit
    ) {
        val listCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, ctx.dp(4), 0, ctx.dp(4))
        }
        lateinit var dialog: AlertDialog
        var selected = false
        items.forEachIndexed { index, text ->
            if (index > 0) listCol.addView(ctx.divider())
            val row = ctx.label(text, 15f, Pal.TEXT).apply {
                setPadding(ctx.dp(20), ctx.dp(14), ctx.dp(20), ctx.dp(14))
                background = ctx.ripple()
                isClickable = true
                setOnClickListener {
                    selected = true
                    dialog.dismiss()
                    onSelect(index)
                }
            }
            listCol.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        dialog = buildDialog(
            ctx = ctx,
            title = title,
            body = ScrollView(ctx).apply { addView(listCol) },
            positiveText = null,
            negativeText = cancelText,
            onPositive = null
        )
        if (onCancel != null) {
            dialog.setOnDismissListener {
                if (!selected) onCancel()
            }
        }
        dialog.show()
    }

    fun input(
        ctx: Context,
        title: String,
        message: String? = null,
        hint: String = "",
        initialValue: String = "",
        isPassword: Boolean = false,
        saveText: String = "Сохранить",
        cancelText: String = "Отмена",
        onSave: (String) -> Unit
    ) {
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(20), ctx.dp(4), ctx.dp(20), ctx.dp(16))
        }
        if (!message.isNullOrBlank()) {
            col.addView(ctx.label(message, 14f, Pal.DIM).apply {
                setLineSpacing(0f, 1.25f)
                setPadding(0, 0, 0, ctx.dp(12))
            })
        }
        val edit = styledEdit(ctx, hint, initialValue, isPassword)
        col.addView(edit, LinearLayout.LayoutParams(MATCH, WRAP))
        val dialog = buildDialog(
            ctx = ctx,
            title = title,
            body = col,
            positiveText = saveText,
            negativeText = cancelText,
            onPositive = { onSave(edit.text.toString()) }
        )
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        edit.requestFocus()
    }

    fun multiChoice(
        ctx: Context,
        title: String,
        options: List<String>,
        checked: BooleanArray,
        inputHint: String? = null,
        positiveText: String = "Готово",
        cancelText: String = "Отмена",
        onConfirm: (typedText: String) -> Unit
    ) {
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(20), ctx.dp(4), ctx.dp(20), ctx.dp(8))
        }
        val edit = if (inputHint != null) {
            styledEdit(ctx, inputHint, "", false).also {
                col.addView(it, LinearLayout.LayoutParams(MATCH, WRAP).apply {
                    bottomMargin = ctx.dp(10)
                })
            }
        } else null

        if (options.isNotEmpty()) {
            val listCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            options.forEachIndexed { i, labelText ->
                val row = LinearLayout(ctx).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    background = ctx.ripple()
                    isClickable = true
                    setPadding(ctx.dp(4), ctx.dp(10), ctx.dp(4), ctx.dp(10))
                }
                val icon = ImageView(ctx).apply {
                    setImageResource(if (checked[i]) R.drawable.circle_done else R.drawable.ring)
                    layoutParams = LinearLayout.LayoutParams(ctx.dp(22), ctx.dp(22)).apply {
                        marginEnd = ctx.dp(12)
                    }
                }
                val txt = ctx.label(labelText, 15f, Pal.TEXT, mono = true)
                row.addView(icon)
                row.addView(txt, LinearLayout.LayoutParams(0, WRAP, 1f))
                row.setOnClickListener {
                    checked[i] = !checked[i]
                    icon.setImageResource(if (checked[i]) R.drawable.circle_done else R.drawable.ring)
                }
                listCol.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
            }
            col.addView(
                ScrollView(ctx).apply { addView(listCol) },
                LinearLayout.LayoutParams(MATCH, WRAP).apply {
                    weight = 1f
                }
            )
        }

        buildDialog(
            ctx = ctx,
            title = title,
            body = col,
            positiveText = positiveText,
            negativeText = cancelText,
            onPositive = { onConfirm(edit?.text?.toString().orEmpty()) }
        ).show()
    }

    fun custom(
        ctx: Context,
        title: String,
        contentView: View,
        positiveText: String = "Готово",
        cancelText: String = "Отмена",
        neutralText: String? = null,
        onNeutral: (() -> Unit)? = null,
        filledButtons: Boolean = false,
        onPositive: () -> Unit
    ) {
        buildDialog(
            ctx = ctx,
            title = title,
            body = contentView,
            positiveText = positiveText,
            negativeText = cancelText,
            neutralText = neutralText,
            onNeutral = onNeutral,
            filledButtons = filledButtons,
            onPositive = onPositive
        ).show()
    }

    /**
     * Нижний лист почти на весь экран: слева «Отмена», по центру заголовок, справа «Готово».
     * [onDone] возвращает true, если лист можно закрыть.
     */
    fun sheet(
        ctx: Context,
        title: String,
        contentView: View,
        cancelText: String = "Отмена",
        doneText: String = "Готово",
        heightFraction: Float = 0.94f,
        onDoneView: ((TextView) -> Unit)? = null,
        backHeader: Boolean = false,
        onDone: () -> Boolean
    ): Dialog {
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val r = ctx.dp(22).toFloat()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Pal.SHEET_BG)
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }
        val header = FrameLayout(ctx).apply { setPadding(ctx.dp(8), ctx.dp(10), ctx.dp(8), ctx.dp(6)) }
        if (backHeader) {
            // Вариант «‹ Заголовок … Готово»
            header.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.icon(R.drawable.ic_back, Pal.LINK_BLUE, box = 40, pad = 9) { dialog.dismiss() })
                addView(ctx.label(title, 20f, Pal.TEXT, bold = true))
            }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.START or Gravity.CENTER_VERTICAL))
        } else {
            header.addView(ctx.label(cancelText, 17f, Pal.LINK_BLUE).apply {
                setPadding(ctx.dp(12), ctx.dp(10), ctx.dp(12), ctx.dp(10))
                background = ctx.ripple()
                isClickable = true
                setOnClickListener { dialog.dismiss() }
            }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.START or Gravity.CENTER_VERTICAL))
            header.addView(ctx.label(title, 18f, Pal.TEXT, bold = true),
                FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        }
        val doneView = ctx.label(doneText, 17f, Pal.LINK_BLUE, bold = true).apply {
            setPadding(ctx.dp(12), ctx.dp(10), ctx.dp(12), ctx.dp(10))
            background = ctx.ripple()
            isClickable = true
            setOnClickListener { if (onDone()) dialog.dismiss() }
        }
        header.addView(doneView, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.END or Gravity.CENTER_VERTICAL))
        onDoneView?.invoke(doneView)
        root.addView(header, LinearLayout.LayoutParams(MATCH, WRAP))
        root.addView(contentView, LinearLayout.LayoutParams(MATCH, 0, 1f))
        showBottom(dialog, root, heightFraction)
        return dialog
    }

    /**
     * Нижняя панель без шапки (скругленный верх, ручка-полоска): выбор вложений и т.п.
     * [content] занимает всю высоту панели.
     */
    /** Панель с произвольным содержимым: снизу экрана или [centered] — карточкой по центру. */
    fun bottomPanel(
        ctx: Context, content: View, heightFraction: Float = 0.62f,
        withHandle: Boolean = true, centered: Boolean = false
    ): Dialog {
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val r = ctx.dp(22).toFloat()
        val b = if (centered) r else 0f
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Pal.SHEET_BG)
                cornerRadii = floatArrayOf(r, r, r, r, b, b, b, b)
            }
            if (centered) {
                clipToOutline = true
                setPadding(0, ctx.dp(12), 0, 0)
            }
        }
        if (withHandle && !centered) {
            root.addView(FrameLayout(ctx).apply {
                addView(View(ctx).apply { background = ctx.roundBg(Pal.SYNTAX, 3) },
                    FrameLayout.LayoutParams(ctx.dp(36), ctx.dp(4), Gravity.CENTER))
            }, LinearLayout.LayoutParams(MATCH, ctx.dp(18)))
        }
        root.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))
        if (centered) {
            dialog.setContentView(root)
            dialog.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setDimAmount(0.6f)
                setGravity(Gravity.CENTER)
                val dm = ctx.resources.displayMetrics
                setLayout(dm.widthPixels - ctx.dp(32), (dm.heightPixels * heightFraction).toInt())
            }
            dialog.show()
        } else showBottom(dialog, root, heightFraction)
        return dialog
    }

    private fun showBottom(dialog: Dialog, root: View, heightFraction: Float) {
        val ctx = dialog.context
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            v.setPadding(0, 0, 0, nav.bottom)
            insets
        }
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.6f)
            setGravity(Gravity.BOTTOM)
            val h = (ctx.resources.displayMetrics.heightPixels * heightFraction).toInt()
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, h)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN)
        }
        dialog.show()
    }

    /** Выбор даты: «Сегодня», «Завтра» или календарь. */
    fun dueSheet(ctx: Context, current: LocalDate?, onPicked: (LocalDate) -> Unit) {
        actions(ctx, "Дата", listOf("Сегодня", "Завтра", "Выбрать дату…")) { which ->
            when (which) {
                0 -> onPicked(LocalDate.now())
                1 -> onPicked(LocalDate.now().plusDays(1))
                2 -> pickDate(ctx, current ?: LocalDate.now(), onPicked)
            }
        }
    }

    fun pickDate(ctx: Context, initial: LocalDate, onPicked: (LocalDate) -> Unit) {
        val dlg = DatePickerDialog(
            ctx,
            R.style.PaperDialogTheme,
            { _, y, m, d -> onPicked(LocalDate.of(y, m + 1, d)) },
            initial.year,
            initial.monthValue - 1,
            initial.dayOfMonth
        )
        dlg.show()
        stylePickerButtons(dlg)
    }

    fun pickTime(ctx: Context, initial: LocalTime, onPicked: (LocalTime) -> Unit) {
        val dlg = TimePickerDialog(
            ctx,
            R.style.PaperDialogTheme,
            { _, hour, minute -> onPicked(LocalTime.of(hour, minute)) },
            initial.hour,
            initial.minute,
            true
        )
        dlg.show()
        stylePickerButtons(dlg)
    }

    private fun stylePickerButtons(dlg: AlertDialog) {
        dlg.getButton(DialogInterface.BUTTON_POSITIVE)?.setTextColor(Pal.ACCENT_COLOR)
        dlg.getButton(DialogInterface.BUTTON_NEGATIVE)?.setTextColor(Pal.DIM)
        dlg.getButton(DialogInterface.BUTTON_NEUTRAL)?.setTextColor(Pal.DIM)
    }

    private fun styledEdit(ctx: Context, hint: String, initialValue: String, isPassword: Boolean): EditText =
        EditText(ctx).apply {
            this.hint = hint
            setText(initialValue)
            setTextColor(Pal.TEXT)
            setHintTextColor(Pal.SYNTAX)
            textSize = 15f
            setSingleLine(true)
            background = ctx.roundStrokeBg(Pal.BG, Pal.DIVIDER, 1f, 8)
            setPadding(ctx.dp(12), ctx.dp(10), ctx.dp(12), ctx.dp(10))
            inputType = if (isPassword) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT
            }
        }

    private fun buildDialog(
        ctx: Context,
        title: String?,
        body: View,
        positiveText: String?,
        negativeText: String?,
        positiveColor: Int = Pal.ACCENT_COLOR,
        neutralText: String? = null,
        onNeutral: (() -> Unit)? = null,
        filledButtons: Boolean = false,
        onPositive: (() -> Unit)?
    ): AlertDialog {
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = ctx.roundStrokeBg(Pal.CARD, Pal.DIVIDER, 1f, 12)
            elevation = 0f
        }
        if (!title.isNullOrBlank()) {
            card.addView(
                ctx.label(title, 18f, Pal.TEXT).apply {
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setPadding(ctx.dp(20), ctx.dp(18), ctx.dp(20), ctx.dp(8))
                }
            )
        }
        card.addView(body, LinearLayout.LayoutParams(MATCH, WRAP))
        card.addView(ctx.divider())

        val actions = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(12), ctx.dp(6), ctx.dp(12), ctx.dp(6))
        }

        val dialog = AlertDialog.Builder(ctx)
            .setView(card)
            .create()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.6f)
        }

        if (!neutralText.isNullOrBlank()) {
            val neutralBtn = ctx.label(neutralText, 14f, Pal.DIM).apply {
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(ctx.dp(10), ctx.dp(10), ctx.dp(10), ctx.dp(10))
                background = ctx.ripple()
                isClickable = true
                setOnClickListener {
                    dialog.dismiss()
                    onNeutral?.invoke()
                }
            }
            actions.addView(neutralBtn, LinearLayout.LayoutParams(0, WRAP, 1f))
        }

        if (filledButtons) {
            // Две крупные кнопки на всю ширину: «Отмена» (тёмная) и основная (синяя)
            actions.setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(16), ctx.dp(16))
            if (!negativeText.isNullOrBlank()) {
                actions.addView(ctx.label(negativeText, 16f, Pal.TEXT).apply {
                    gravity = Gravity.CENTER
                    background = ctx.roundBg(Pal.TAG_BG, 14)
                    foreground = ctx.ripple()
                    isClickable = true
                    setOnClickListener { dialog.dismiss() }
                }, LinearLayout.LayoutParams(0, ctx.dp(50), 1f).apply { marginEnd = ctx.dp(6) })
            }
            if (!positiveText.isNullOrBlank()) {
                actions.addView(ctx.label(positiveText, 16f, Color.WHITE, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = ctx.roundBg(Pal.BLUE_BTN, 14)
                    foreground = ctx.ripple()
                    isClickable = true
                    setOnClickListener {
                        dialog.dismiss()
                        onPositive?.invoke()
                    }
                }, LinearLayout.LayoutParams(0, ctx.dp(50), 1f).apply { marginStart = ctx.dp(6) })
            }
            card.addView(actions, LinearLayout.LayoutParams(MATCH, WRAP))
            return dialog
        }

        if (!negativeText.isNullOrBlank()) {
            val negBtn = ctx.label(negativeText, 14f, Pal.DIM).apply {
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(ctx.dp(14), ctx.dp(10), ctx.dp(14), ctx.dp(10))
                background = ctx.ripple()
                isClickable = true
                setOnClickListener { dialog.dismiss() }
            }
            actions.addView(negBtn)
        }
        if (!positiveText.isNullOrBlank()) {
            val posBtn = ctx.label(positiveText, 14f, positiveColor, bold = true).apply {
                setPadding(ctx.dp(14), ctx.dp(10), ctx.dp(14), ctx.dp(10))
                background = ctx.ripple()
                isClickable = true
                setOnClickListener {
                    dialog.dismiss()
                    onPositive?.invoke()
                }
            }
            actions.addView(posBtn)
        }
        card.addView(actions, LinearLayout.LayoutParams(MATCH, WRAP))
        return dialog
    }
}

private const val PAPER_TOAST_TAG = "paper_toast_overlay"

fun Context.paperToast(message: CharSequence, isLong: Boolean = false) {
    val activity = this as? Activity
    val decor = activity?.window?.decorView as? ViewGroup
    if (decor == null) {
        Toast.makeText(this, message, if (isLong) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
        return
    }

    var toastView = decor.findViewWithTag<TextView>(PAPER_TOAST_TAG)
    if (toastView == null) {
        toastView = TextView(this).apply {
            tag = PAPER_TOAST_TAG
            textSize = 13.5f
            setTextColor(Pal.TEXT)
            background = roundStrokeBg(Pal.CARD, Pal.DIVIDER, 1f, 10)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            gravity = Gravity.CENTER
            elevation = 0f
            isClickable = false
            isFocusable = false
        }
        val lp = FrameLayout.LayoutParams(WRAP, WRAP).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            leftMargin = dp(24)
            rightMargin = dp(24)
            bottomMargin = dp(84)
        }
        decor.addView(toastView, lp)
    }

    val prevHide = toastView.getTag(R.id.paper_toast_runnable) as? Runnable
    if (prevHide != null) toastView.removeCallbacks(prevHide)

    toastView.animate().cancel()
    toastView.text = message
    toastView.visibility = View.VISIBLE
    toastView.alpha = 0f
    toastView.animate().alpha(1f).setDuration(150).start()

    val hideRunnable = Runnable {
        toastView.animate()
            .alpha(0f)
            .setDuration(200)
            .withEndAction { toastView.visibility = View.GONE }
            .start()
    }
    toastView.setTag(R.id.paper_toast_runnable, hideRunnable)
    toastView.postDelayed(hideRunnable, if (isLong) 3200L else 1800L)
}
