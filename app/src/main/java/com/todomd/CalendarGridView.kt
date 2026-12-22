package com.todomd

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextUtils
import android.text.TextPaint
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Календарная сетка с тремя состояниями (progress 0, 1, 2):
 * 0 — одна неделя, 1 — месяц, 2 — месяц с мини-плашками задач.
 * Состояние меняется протягиванием за серую полоску (или вниз по неделе),
 * в раскрытом виде сетка прокручивается по неделям, а неделя в фокусе становится выбранной.
 */
class CalendarGridView(ctx: Context) : View(ctx) {

    class Mini(val title: String, val color: Int)

    /** Дата выбрана пользователем (нажатие, свайп недели, прокрутка месяца). */
    var onDateSelected: ((LocalDate) -> Unit)? = null

    var selected: LocalDate = LocalDate.now()
        private set

    private val base = LocalDate.of(2000, 1, 3) // понедельник
    private val d = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val minFling = ViewConfiguration.get(ctx).scaledMinimumFlingVelocity

    private val padX = 8 * d
    private val hdrH = 30 * d
    private val handleH = 26 * d
    private val cellCompact = 52 * d
    private val cellFull = 88 * d
    private val dragRange = 170 * d

    private var progress = 0f
    private var topRow = rowOf(LocalDate.now()).toFloat()
    private var hOffset = 0f
    private var data: Map<LocalDate, List<Mini>> = emptyMap()
    private var today: LocalDate = LocalDate.now()

    private val numPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 17 * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
        typeface = Pal.FONT_MEDIUM
    }
    private val smallPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9 * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
        color = Pal.DIM
    }
    private val plateText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.5f * resources.displayMetrics.scaledDensity
        typeface = Typeface.DEFAULT_BOLD
    }
    private val hdrPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12 * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
        color = Pal.DIM
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint().apply { color = Pal.DIVIDER; strokeWidth = 1f }
    private val rect = RectF()
    private val dow = listOf("П", "В", "С", "Ч", "П", "С", "В")

    // ---------- геометрия ----------

    private fun rowOf(date: LocalDate): Int = Math.floorDiv(ChronoUnit.DAYS.between(base, date), 7L).toInt()
    private fun rowStart(row: Int): LocalDate = base.plusWeeks(row.toLong())
    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun clamp01(v: Float) = max(0f, min(1f, v))

    private fun visibleRows(p: Float) = if (p <= 1f) 1f + 4f * p else 5f - (p - 1f)
    private fun cellH(p: Float) = lerp(cellCompact, cellFull, clamp01(p - 1f))
    private fun gridH() = visibleRows(progress) * cellH(progress)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (hdrH + gridH() + handleH).roundToInt())
    }

    // ---------- публичный API ----------

    fun setData(map: Map<LocalDate, List<Mini>>) {
        data = map
        today = LocalDate.now()
        invalidate()
    }

    /** Выбор даты извне (лента задач, восстановление состояния) без вызова onDateSelected. */
    fun setSelectedExternal(date: LocalDate, animate: Boolean = true) {
        selected = date
        val row = rowOf(date)
        val rows = visibleRows(progress)
        val inView = row >= topRow - 0.01f && row <= topRow + ceil(rows) - 1 + 0.01f
        if (progress < 0.01f || !inView) animateTopRow(row.toFloat(), animate)
        invalidate()
    }

    fun toggle() = animateProgress(if (progress < 0.5f) 1f else 0f)

    // ---------- анимации ----------

    private var progressAnim: ValueAnimator? = null
    private var rowAnim: ValueAnimator? = null

    private fun cancelAnims() {
        progressAnim?.cancel(); rowAnim?.cancel()
    }

    private fun animateProgress(target: Float) {
        progressAnim?.cancel()
        val from = progress
        val fromRow = topRow
        val toRow = if (target == 0f) rowOf(selected).toFloat() else topRow
        progressAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260
            interpolator = DecelerateInterpolator(1.4f)
            addUpdateListener {
                val f = it.animatedValue as Float
                progress = lerp(from, target, f)
                topRow = lerp(fromRow, toRow, f)
                requestLayout(); invalidate()
            }
            start()
        }
    }

    private fun animateTopRow(target: Float, animate: Boolean, onEnd: (() -> Unit)? = null) {
        rowAnim?.cancel()
        if (!animate) {
            topRow = target; invalidate(); onEnd?.invoke(); return
        }
        val from = topRow
        rowAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { topRow = lerp(from, target, it.animatedValue as Float); invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(a: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(a: android.animation.Animator) { if (!cancelled) onEnd?.invoke() }
            })
            start()
        }
    }

    private fun animateHOffset(target: Float, onEnd: () -> Unit) {
        val from = hOffset
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 200
            interpolator = DecelerateInterpolator()
            addUpdateListener { hOffset = lerp(from, target, it.animatedValue as Float); invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { onEnd() }
            })
            start()
        }
    }

    // ---------- отрисовка ----------

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val cw = (w - 2 * padX) / 7f
        val ch = cellH(progress)
        val t = clamp01(progress - 1f)

        for (c in 0..6) canvas.drawText(dow[c], padX + cw * c + cw / 2, centerBaseline(hdrPaint, hdrH / 2), hdrPaint)

        val gh = gridH()
        canvas.save()
        canvas.clipRect(0f, hdrH, w, hdrH + gh)
        if (progress < 0.01f && hOffset != 0f) {
            val r = topRow.roundToInt()
            for (k in -1..1) drawRow(canvas, r + k, hdrH, hOffset + k * w, cw, ch, t)
        } else {
            val first = floor(topRow).toInt()
            val last = first + ceil(visibleRows(progress)).toInt() + 1
            for (r in first..last) drawRow(canvas, r, hdrH + (r - topRow) * ch, 0f, cw, ch, t)
        }
        canvas.restore()

        // Серая полоска
        fill.color = Pal.DONE
        fill.alpha = 190
        val cy = hdrH + gh + handleH / 2
        rect.set(w / 2 - 18 * d, cy - 2 * d, w / 2 + 18 * d, cy + 2 * d)
        canvas.drawRoundRect(rect, 2 * d, 2 * d, fill)
        fill.alpha = 255
    }

    private fun drawRow(canvas: Canvas, row: Int, y: Float, xo: Float, cw: Float, ch: Float, t: Float) {
        val start = rowStart(row)
        if (t > 0f) {
            line.alpha = (110 * t).toInt()
            canvas.drawLine(0f, y + ch, width.toFloat(), y + ch, line)
        }
        for (c in 0..6) drawCell(canvas, start.plusDays(c.toLong()), padX + c * cw + xo, y, cw, ch, t)
    }

    private fun drawCell(canvas: Canvas, date: LocalDate, x: Float, y: Float, cw: Float, ch: Float, t: Float) {
        val cx = x + cw / 2
        val isSel = date == selected
        if (t > 0f) {
            line.alpha = (110 * t).toInt()
            canvas.drawLine(x + cw, y, x + cw, y + ch, line)
            if (isSel) {
                fill.color = Pal.TASK_CHIP_BG
                fill.alpha = (255 * t).toInt()
                rect.set(x + 2 * d, y + 2 * d, x + cw - 2 * d, y + ch - 2 * d)
                canvas.drawRoundRect(rect, 8 * d, 8 * d, fill)
                fill.alpha = 255
            }
        }
        var numCy = lerp(y + ch / 2, y + 22 * d, t)
        val firstOfMonth = date.dayOfMonth == 1 && progress > 0.3f
        if (firstOfMonth) {
            smallPaint.alpha = (255 * min(1f, progress)).toInt()
            canvas.drawText(monthShort(date), cx, numCy - 9 * d, smallPaint)
            numCy += 7 * d
        }
        val items = data[date].orEmpty()
        if (isSel) {
            fill.color = Pal.BLUE
            canvas.drawCircle(cx, numCy, 18 * d, fill)
            numPaint.color = Color.WHITE
            numPaint.typeface = Pal.FONT_MEDIUM_BOLD
        } else {
            numPaint.color = when {
                date == today -> Pal.LINK_BLUE
                date.isBefore(today) -> Pal.DONE
                else -> Pal.TEXT
            }
            numPaint.typeface = if (date == today) Pal.FONT_MEDIUM_BOLD else Pal.FONT_MEDIUM
        }
        canvas.drawText(date.dayOfMonth.toString(), cx, centerBaseline(numPaint, numCy), numPaint)

        if (items.isEmpty()) return
        if (t < 1f && !isSel) {
            fill.color = Pal.BLUE
            fill.alpha = (255 * (1f - t)).toInt()
            canvas.drawCircle(cx, numCy + 22 * d, 2.5f * d, fill)
            fill.alpha = 255
        }
        if (t > 0.02f) drawPlates(canvas, items, x, numCy + 22 * d, cw, t)
    }

    private fun drawPlates(canvas: Canvas, items: List<Mini>, x: Float, top: Float, cw: Float, t: Float) {
        val plateH = 15 * d
        val gap = 2 * d
        val shown = items.take(2)
        var y = top
        val alpha = (255 * t).toInt()
        for (m in shown) {
            fill.color = m.color
            fill.alpha = (alpha * 0.62f).toInt()
            rect.set(x + 2 * d, y, x + cw - 2 * d, y + plateH)
            canvas.drawRoundRect(rect, 3 * d, 3 * d, fill)
            plateText.color = Pal.TEXT
            plateText.alpha = alpha
            val text = TextUtils.ellipsize(m.title, plateText, cw - 12 * d, TextUtils.TruncateAt.END).toString()
            canvas.drawText(text, x + 5 * d, centerBaseline(plateText, y + plateH / 2), plateText)
            y += plateH + gap
        }
        if (items.size > 2) {
            smallPaint.alpha = alpha
            canvas.drawText("+${items.size - 2} ещё", x + cw / 2, centerBaseline(smallPaint, y + 6 * d), smallPaint)
            smallPaint.alpha = 255
        }
        fill.alpha = 255
    }

    private fun monthShort(date: LocalDate): String =
        date.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale("ru"))
            .replaceFirstChar { it.uppercase() }

    private fun centerBaseline(p: Paint, cy: Float) = cy - (p.ascent() + p.descent()) / 2

    // ---------- жесты ----------

    private enum class Mode { NONE, PROGRESS, HSWIPE, VSCROLL, IGNORE }

    private var mode = Mode.NONE
    private var downX = 0f
    private var downY = 0f
    private var startProgress = 0f
    private var startTop = 0f
    private var downInHandle = false
    private var velocity: VelocityTracker? = null

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (velocity == null) velocity = VelocityTracker.obtain()
        velocity!!.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelAnims()
                mode = Mode.NONE
                downX = e.x; downY = e.y
                startProgress = progress
                startTop = topRow
                downInHandle = e.y > hdrH + gridH() - 6 * d
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - downX
                val dy = e.y - downY
                if (mode == Mode.NONE && (abs(dx) > slop || abs(dy) > slop)) {
                    mode = when {
                        downInHandle -> Mode.PROGRESS
                        progress < 0.01f -> when {
                            abs(dx) > abs(dy) -> Mode.HSWIPE
                            dy > 0 -> Mode.PROGRESS
                            else -> Mode.IGNORE
                        }
                        abs(dy) > abs(dx) -> Mode.VSCROLL
                        else -> Mode.IGNORE
                    }
                    if (mode != Mode.IGNORE) parent?.requestDisallowInterceptTouchEvent(true)
                    if (mode == Mode.PROGRESS) { downY = e.y; startProgress = progress }
                }
                when (mode) {
                    Mode.PROGRESS -> {
                        progress = max(0f, min(2f, startProgress + (e.y - downY) / dragRange))
                        requestLayout(); invalidate()
                    }
                    Mode.HSWIPE -> { hOffset = dx.coerceIn(-width.toFloat(), width.toFloat()); invalidate() }
                    Mode.VSCROLL -> { topRow = startTop - dy / cellH(progress); invalidate() }
                    else -> Unit
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocity!!.computeCurrentVelocity(1000)
                val vx = velocity!!.xVelocity
                val vy = velocity!!.yVelocity
                velocity!!.recycle(); velocity = null
                val up = e.actionMasked == MotionEvent.ACTION_UP
                when (mode) {
                    Mode.NONE -> if (up) tap(e.x, e.y)
                    Mode.PROGRESS -> {
                        val proj = progress + (if (abs(vy) > minFling) vy / (dragRange * 3f) else 0f)
                        animateProgress(proj.coerceIn(0f, 2f).roundToInt().toFloat())
                    }
                    Mode.HSWIPE -> finishHSwipe(vx)
                    Mode.VSCROLL -> {
                        val ch = cellH(progress)
                        val proj = topRow - (if (abs(vy) > minFling) vy / ch * 0.22f else 0f)
                        animateTopRow(proj.roundToInt().toFloat(), true) { commitFocus() }
                    }
                    else -> Unit
                }
                mode = Mode.NONE
                return true
            }
        }
        return true
    }

    private fun tap(x: Float, y: Float) {
        if (y < hdrH || y > hdrH + gridH()) return
        val cw = (width - 2 * padX) / 7f
        val col = ((x - padX) / cw).toInt().coerceIn(0, 6)
        val row = floor(topRow + (y - hdrH) / cellH(progress)).toInt()
        val date = rowStart(row).plusDays(col.toLong())
        selected = date
        invalidate()
        onDateSelected?.invoke(date)
    }

    private fun finishHSwipe(vx: Float) {
        val w = width.toFloat()
        val dir = when {
            hOffset < -w / 4 || vx < -900 && hOffset < 0 -> 1
            hOffset > w / 4 || vx > 900 && hOffset > 0 -> -1
            else -> 0
        }
        if (dir == 0) {
            animateHOffset(0f) {}
            return
        }
        animateHOffset(-dir * w) {
            selected = selected.plusWeeks(dir.toLong())
            topRow = rowOf(selected).toFloat()
            hOffset = 0f
            invalidate()
            onDateSelected?.invoke(selected)
        }
    }

    /** Неделя в фокусе (верхняя строка) становится выбранной: тот же день недели. */
    private fun commitFocus() {
        val date = rowStart(topRow.roundToInt()).plusDays((selected.dayOfWeek.value - 1).toLong())
        if (date != selected) {
            selected = date
            invalidate()
            onDateSelected?.invoke(date)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancelAnims()
        velocity?.recycle(); velocity = null
    }
}
