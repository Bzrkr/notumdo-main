package com.todomd

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * «Изменить фон»: палитра (оттенок × насыщенность), полоса яркости и поля R/G/B/#.
 * Цвет = HSV(оттенок, насыщенность, яркость); правая половина полосы добавляет белый.
 */
object ColorEditor {

    /** Блок палитры: квадрат оттенка/насыщенности, полоса яркости, образец и поля R/G/B/#. */
    class Picker(val view: View, private val getter: () -> Int) {
        val color: Int get() = getter() or 0xFF000000.toInt()
    }

    fun buildPicker(ctx: Context, initial: Int, onChange: (Int) -> Unit): Picker {
        var current = initial
        var updating = false

        val pickerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(ctx.dp(16), ctx.dp(16), ctx.dp(16), ctx.dp(12))
        }
        val left = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val plane = HueSatPlane(ctx)
        val bar = LightnessBar(ctx)
        left.addView(plane, LinearLayout.LayoutParams(MATCH, WRAP))
        left.addView(bar, LinearLayout.LayoutParams(MATCH, ctx.dp(40)).apply { topMargin = ctx.dp(8) })
        pickerRow.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f))

        val right = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val swatch = View(ctx)
        right.addView(swatch, LinearLayout.LayoutParams(MATCH, ctx.dp(86)).apply { bottomMargin = ctx.dp(8) })
        fun field(name: String, hex: Boolean): EditText {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(ctx.label(name, 15f, Pal.DIM), LinearLayout.LayoutParams(ctx.dp(22), WRAP))
            val edit = EditText(ctx).apply {
                setTextColor(Pal.TEXT)
                textSize = 16f
                background = null
                gravity = Gravity.CENTER
                setSingleLine(true)
                setPadding(0, ctx.dp(6), 0, ctx.dp(6))
                if (hex) {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    filters = arrayOf<InputFilter>(InputFilter.LengthFilter(6))
                } else {
                    inputType = InputType.TYPE_CLASS_NUMBER
                    filters = arrayOf<InputFilter>(InputFilter.LengthFilter(3))
                }
            }
            row.addView(edit, LinearLayout.LayoutParams(0, WRAP, 1f))
            right.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
            right.addView(ctx.divider())
            return edit
        }
        val rEdit = field("R", false)
        val gEdit = field("G", false)
        val bEdit = field("B", false)
        val hexEdit = field("#", true)
        pickerRow.addView(right, LinearLayout.LayoutParams(ctx.dp(104), WRAP).apply { marginStart = ctx.dp(14) })

        fun render(fromFields: Boolean) {
            updating = true
            swatch.background = ctx.roundBg(current, 16)
            if (!fromFields) {
                rEdit.setText(Color.red(current).toString())
                gEdit.setText(Color.green(current).toString())
                bEdit.setText(Color.blue(current).toString())
                hexEdit.setText(ListStore.hex(current).removePrefix("#").lowercase())
            }
            bar.setBase(plane.hue, plane.sat)
            updating = false
            onChange(current)
        }

        fun setControlsFrom(color: Int) {
            val hsv = FloatArray(3)
            Color.colorToHSV(color, hsv)
            plane.set(hsv[0], hsv[1])
            bar.set(hsv[2] * 0.5f)
        }

        fun recompute() {
            current = colorFrom(plane.hue, plane.sat, bar.t)
            render(false)
        }
        plane.onChange = { recompute() }
        bar.onChange = { recompute() }

        val rgbWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (updating) return
                val r = rEdit.text.toString().toIntOrNull()?.coerceIn(0, 255) ?: return
                val g = gEdit.text.toString().toIntOrNull()?.coerceIn(0, 255) ?: return
                val b = bEdit.text.toString().toIntOrNull()?.coerceIn(0, 255) ?: return
                current = Color.rgb(r, g, b)
                setControlsFrom(current)
                updating = true
                hexEdit.setText(ListStore.hex(current).removePrefix("#").lowercase())
                updating = false
                render(true)
            }
        }
        rEdit.addTextChangedListener(rgbWatcher)
        gEdit.addTextChangedListener(rgbWatcher)
        bEdit.addTextChangedListener(rgbWatcher)
        hexEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (updating) return
                val txt = s?.toString().orEmpty()
                if (txt.length != 6) return
                val c = runCatching { Color.parseColor("#$txt") }.getOrNull() ?: return
                current = c
                setControlsFrom(c)
                updating = true
                rEdit.setText(Color.red(c).toString())
                gEdit.setText(Color.green(c).toString())
                bEdit.setText(Color.blue(c).toString())
                updating = false
                render(true)
            }
        })

        setControlsFrom(current)
        render(false)
        return Picker(pickerRow) { current }
    }

    /** «Изменить фон» списка: превью с эмодзи + палитра, кнопки «Отмена»/«Сохранить». */
    fun show(ctx: Context, initial: Int, emoji: String, onSave: (Int) -> Unit) {
        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val preview = TextView(ctx).apply {
            text = emoji
            textSize = 44f
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        body.addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER
            setPadding(0, ctx.dp(8), 0, ctx.dp(16))
            addView(preview, LinearLayout.LayoutParams(ctx.dp(100), ctx.dp(100)))
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        body.addView(ctx.divider())
        val picker = buildPicker(ctx, initial) { c -> preview.background = ctx.circleBg(c) }
        body.addView(picker.view, LinearLayout.LayoutParams(MATCH, WRAP))

        PaperModal.custom(
            ctx = ctx,
            title = "Изменить фон",
            contentView = body,
            positiveText = "Сохранить",
            cancelText = "Отмена",
            filledButtons = true
        ) { onSave(picker.color) }
    }

    /**
     * «Цвет папки»: палитра в карточке и «Предпросмотр вкладки» — панель папок,
     * где [folderName] активна и окрашена в выбранный цвет.
     */
    fun showForFolder(ctx: Context, initial: Int, folderName: String, folders: List<String>, onDone: (Int) -> Unit) {
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(12), ctx.dp(8), ctx.dp(12), ctx.dp(12))
        }
        val tabsRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tabNames = (listOf(ListStore.FOLDER_ALL) + folders.filter { it != folderName }.take(1) + folderName +
            folders.filter { it != folderName }.drop(1)).distinct().take(5)
        fun renderTabs(color: Int) {
            tabsRow.removeAllViews()
            for (name in tabNames) tabsRow.addView(FolderTabs.chip(ctx, name, name == folderName, color),
                LinearLayout.LayoutParams(WRAP, ctx.dp(38)).apply { marginEnd = ctx.dp(4) })
        }
        val picker = buildPicker(ctx, initial) { c -> renderTabs(c) }
        content.addView(LinearLayout(ctx).apply {
            background = ctx.roundBg(Pal.CARD, 20)
            addView(picker.view, LinearLayout.LayoutParams(MATCH, WRAP))
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        content.addView(ctx.label("Предпросмотр вкладки", 15f, Pal.LINK_BLUE, bold = true).apply {
            setPadding(ctx.dp(4), ctx.dp(20), 0, ctx.dp(10))
        })
        content.addView(android.widget.HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            background = ctx.roundBg(Pal.CARD, 18)
            setPadding(ctx.dp(10), ctx.dp(12), ctx.dp(10), ctx.dp(12))
            addView(tabsRow)
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        renderTabs(picker.color)

        PaperModal.sheet(ctx, "Цвет папки", android.widget.ScrollView(ctx).apply { addView(content) }) {
            onDone(picker.color)
            true
        }
    }

    /** t ∈ [0; 0.5] — яркость HSV, t ∈ (0.5; 1] — подмешивание белого. */
    fun colorFrom(hue: Float, sat: Float, t: Float): Int {
        return if (t <= 0.5f) {
            Color.HSVToColor(floatArrayOf(hue, sat, (t * 2f).coerceIn(0f, 1f)))
        } else {
            val base = Color.HSVToColor(floatArrayOf(hue, sat, 1f))
            val w = ((t - 0.5f) * 2f).coerceIn(0f, 1f)
            fun ch(c: Int) = (c + (255 - c) * w).toInt()
            Color.rgb(ch(Color.red(base)), ch(Color.green(base)), ch(Color.blue(base)))
        }
    }

    /** Квадрат: по горизонтали оттенок, сверху вниз насыщенность убывает. */
    @SuppressLint("ViewConstructor")
    private class HueSatPlane(ctx: Context) : View(ctx) {
        var hue = 0f
            private set
        var sat = 1f
            private set
        var onChange: (() -> Unit)? = null

        private val radius = ctx.dp(14).toFloat()
        private val rect = RectF()
        private val clip = Path()
        private val huePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = ctx.dp(2).toFloat() + 0.5f
            color = Color.WHITE
        }

        fun set(h: Float, s: Float) {
            hue = h.coerceIn(0f, 360f)
            sat = s.coerceIn(0f, 1f)
            invalidate()
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            setMeasuredDimension(w, w)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            rect.set(0f, 0f, w.toFloat(), h.toFloat())
            clip.reset()
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
            val hues = IntArray(7) { Color.HSVToColor(floatArrayOf(it * 60f % 360f, 1f, 1f)) }
            huePaint.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, hues, null, Shader.TileMode.CLAMP)
            whitePaint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
                Color.TRANSPARENT, Color.WHITE, Shader.TileMode.CLAMP)
        }

        override fun onDraw(canvas: Canvas) {
            canvas.save()
            canvas.clipPath(clip)
            canvas.drawRect(rect, huePaint)
            canvas.drawRect(rect, whitePaint)
            canvas.restore()
            val x = hue / 360f * width
            val y = (1f - sat) * height
            canvas.drawCircle(x.coerceIn(radius * 0.8f, width - radius * 0.8f),
                y.coerceIn(radius * 0.8f, height - radius * 0.8f), context.dp(10).toFloat(), ringPaint)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            parent?.requestDisallowInterceptTouchEvent(true)
            hue = (event.x / width).coerceIn(0f, 1f) * 360f
            sat = 1f - (event.y / height).coerceIn(0f, 1f)
            invalidate()
            onChange?.invoke()
            return true
        }
    }

    /** Полоса: чёрный → выбранный оттенок → белый, с треугольными маркерами сверху и снизу. */
    @SuppressLint("ViewConstructor")
    private class LightnessBar(ctx: Context) : View(ctx) {
        var t = 0.5f
            private set
        var onChange: (() -> Unit)? = null

        private var hue = 0f
        private var sat = 1f
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val tri = Path()
        private val markH = ctx.dp(7).toFloat()

        fun set(value: Float) {
            t = value.coerceIn(0f, 1f)
            invalidate()
        }

        fun setBase(h: Float, s: Float) {
            hue = h
            sat = s
            updateShader()
            invalidate()
        }

        private fun updateShader() {
            if (width == 0) return
            val base = Color.HSVToColor(floatArrayOf(hue, sat, 1f))
            barPaint.shader = LinearGradient(0f, 0f, width.toFloat(), 0f,
                intArrayOf(Color.BLACK, base, Color.WHITE), null, Shader.TileMode.CLAMP)
            markPaint.color = base
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            rect.set(0f, markH + context.dp(2), w.toFloat(), h - markH - context.dp(2))
            updateShader()
        }

        override fun onDraw(canvas: Canvas) {
            val r = rect.height() / 2f
            canvas.drawRoundRect(rect, r, r, barPaint)
            val x = (t * width).coerceIn(markH, width - markH)
            tri.reset()
            tri.moveTo(x - markH * 0.7f, 0f); tri.lineTo(x + markH * 0.7f, 0f); tri.lineTo(x, markH); tri.close()
            tri.moveTo(x - markH * 0.7f, height.toFloat()); tri.lineTo(x + markH * 0.7f, height.toFloat())
            tri.lineTo(x, height - markH); tri.close()
            canvas.drawPath(tri, markPaint)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            parent?.requestDisallowInterceptTouchEvent(true)
            t = (event.x / width).coerceIn(0f, 1f)
            invalidate()
            onChange?.invoke()
            return true
        }
    }
}
