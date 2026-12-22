package com.todomd

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

object Pal {
    val BG = Color.parseColor("#111113")
    val CARD = Color.parseColor("#25262B")
    val CARD_STROKE = Color.parseColor("#32333A")
    val CHIP_BG = Color.parseColor("#28292F")
    val TEXT = Color.parseColor("#FFFFFF")
    val DIM = Color.parseColor("#8E909A")
    val DONE = Color.parseColor("#6E707A")
    val SYNTAX = Color.parseColor("#636570")
    val DIVIDER = Color.parseColor("#2A2B32")
    val ACCENT_COLOR = Color.parseColor("#4B6BFF")
    val SYNC = Color.parseColor("#1FA85B")
    val TAG_BG = Color.parseColor("#2D2E35")
    val TAG_TEXT = Color.parseColor("#B4B6C2")
    val STAR = Color.parseColor("#F43F63")
    val STAR_INACTIVE = Color.parseColor("#4A4C56")

    val CHIP = CHIP_BG
    val BLUE = Color.parseColor("#4B6BFF")
    val ORANGE = Color.parseColor("#F58216")
    val PINK = Color.parseColor("#F43F63")
    val GREEN = Color.parseColor("#1FA85B")
    val RED = Color.parseColor("#F43F63")
    val NAV_BG = Color.parseColor("#EB222329")
    val NAV_STROKE = Color.parseColor("#3D3F49")
    val NAV_ACTIVE = Color.parseColor("#373A4A")
    val DOT_INACTIVE = Color.parseColor("#3A3C45")

    // Главный экран SavedDo: сегменты папок, бейджи умных карточек, теги
    val PURPLE = Color.parseColor("#8B6CF0")
    val AMBER = Color.parseColor("#E9A23B")
    val SLATE = Color.parseColor("#7C7F8C")
    val ROSE = Color.parseColor("#EC6A8C")
    val BADGE_DARK_TEXT = Color.parseColor("#15161A")
    val BADGE_LIGHT = Color.parseColor("#B4C6FF")
    val SEG_BG = Color.parseColor("#1E2028")
    val SEG_ACTIVE_BG = Color.parseColor("#2E3654")
    val SEG_ACTIVE_TEXT = Color.parseColor("#93B0FF")
    val SEG_TEXT = Color.parseColor("#E4E5EC")
    val LINK_BLUE = Color.parseColor("#7B9BFF")

    // Папки: 5 цветов панели «Цвет папки» и цвета по умолчанию
    val FOLDER_PRESETS: List<Int> = listOf(
        Color.parseColor("#6E8FFF"), // синий
        Color.parseColor("#EE6B62"), // красный
        Color.parseColor("#EE9A50"), // оранжевый
        Color.parseColor("#DB8AA0"), // розовый
        Color.parseColor("#B7BD45")  // оливковый
    )
    val FOLDER_GREEN = Color.parseColor("#4FC38A")
    val FOLDER_PURPLE = Color.parseColor("#9B7CF5")
    val DANGER_BG = Color.parseColor("#2A1B20")

    // Редактор списка (лист «Новый список» и «Изменить фон»)
    val SHEET_BG = Color.parseColor("#1C1D22")
    val LIST_BG_PRESETS: List<Int> = listOf(
        Color.parseColor("#2FC6F6"), // голубой
        Color.parseColor("#22B8A9"), // бирюзовый
        Color.parseColor("#5CCF52"), // зелёный
        Color.parseColor("#FF9F1C"), // оранжевый
        Color.parseColor("#FF5F7E"), // розовый
        Color.parseColor("#A56BF5")  // фиолетовый
    )

    // Redesigned Task List (image 2) & Task Detail (image 1) surfaces
    val LIST_CARD = Color.parseColor("#1A1C24")
    val LIST_CARD_STROKE = Color.parseColor("#262A36")
    val LIST_CHIP_BG = Color.parseColor("#242733")
    val TIME_CHIP_BG = Color.parseColor("#1D2847")
    val TIME_CHIP_TEXT = Color.parseColor("#6F96FF")
    val IMPORTANT_BG = Color.parseColor("#4A202B")
    val IMPORTANT_TEXT = Color.parseColor("#FF758F")
    val GREEN_TRACK = Color.parseColor("#2A2D39")
    val GREEN_FILL = Color.parseColor("#34C759")
    val GREEN_TINT_BG = Color.parseColor("#1C452D")
    /** Единая карточка задачи во всех списках. */
    val TASK_CARD = Color.parseColor("#1C1C1E")
    /** Чипс списка/папки и вложений на карточке задачи. */
    val TASK_CHIP_BG = Color.parseColor("#252B45")
    val TASK_CHIP_TEXT = Color.parseColor("#8FA6FF")
    val BLUE_BTN = Color.parseColor("#3E6DFF")
    val BLUE_ICON_BG = Color.parseColor("#1D2847")
    val INPUT_PILL_BG = Color.parseColor("#191B23")
    val INPUT_PILL_STROKE = Color.parseColor("#2C3040")
    val DATE_PILL_BG = Color.parseColor("#191B22")
    val DATE_PILL_STROKE = Color.parseColor("#292C38")

    val DETAIL_BG = Color.parseColor("#12141C")
    val DETAIL_HEADER = Color.parseColor("#171A24")
    val DETAIL_HEADER_STROKE = Color.parseColor("#232736")
    val DETAIL_CARD = Color.parseColor("#1C1F2B")
    val DETAIL_CARD_STROKE = Color.parseColor("#272B3C")
    val DETAIL_TILE = Color.parseColor("#272C3E")
    val DETAIL_TILE_SUBTLE = Color.parseColor("#232735")
    val DETAIL_ACCENT = Color.parseColor("#8E9EFF")
    val DETAIL_PROG_START = Color.parseColor("#8E76FF")
    val DETAIL_PROG_END = Color.parseColor("#6392FF")
    val DETAIL_CHECK_FILL = Color.parseColor("#738BFF")
    val DETAIL_RING = Color.parseColor("#8D94AA")
    val ATT_CARD_BG = Color.parseColor("#222634")
    val ATT_CARD_STROKE = Color.parseColor("#2F3548")
    val ATT_THUMB_BG = Color.parseColor("#818DB3")

    val FONT_MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val FONT_MEDIUM_BOLD: Typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

private val rippleTypedValue = ThreadLocal.withInitial { TypedValue() }

fun Context.ripple(): Drawable? {
    val tv = rippleTypedValue.get() ?: TypedValue()
    return if (theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true) && tv.resourceId != 0) {
        getDrawable(tv.resourceId)
    } else null
}

fun Context.circleBg(fill: Int): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(fill)
}

fun Context.roundBg(fill: Int, radiusDp: Int = 12): GradientDrawable = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = dp(radiusDp).toFloat()
}

fun Context.roundStrokeBg(fill: Int, strokeColor: Int, strokeDp: Float = 1f, radiusDp: Int = 12): GradientDrawable =
    GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radiusDp).toFloat()
        setStroke(dp(strokeDp.toInt()).coerceAtLeast(1), strokeColor)
    }

fun Context.ringCircleBg(strokeColor: Int, strokeDp: Float = 2f, fill: Int = Color.TRANSPARENT): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(fill)
        setStroke((strokeDp * resources.displayMetrics.density + 0.5f).toInt().coerceAtLeast(2), strokeColor)
    }

fun Context.gradientRoundBg(startColor: Int, endColor: Int, radiusDp: Int = 8): GradientDrawable =
    GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(startColor, endColor)).apply {
        cornerRadius = dp(radiusDp).toFloat()
    }

fun Context.label(text: CharSequence, sp: Float, color: Int, bold: Boolean = false, mono: Boolean = false): TextView =
    TextView(this).apply {
        this.text = text
        textSize = sp
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        if (mono) typeface = Typeface.MONOSPACE
    }

fun Context.icon(
    res: Int,
    tint: Int?,
    box: Int = 48,
    pad: Int = 12,
    click: ((View) -> Unit)? = null
): ImageView {
    val v = ImageView(this)
    v.setImageResource(res)
    if (tint != null) v.setColorFilter(tint)
    v.setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
    v.layoutParams = LinearLayout.LayoutParams(dp(box), dp(box))
    if (click != null) {
        v.setOnClickListener { click(it) }
        v.background = ripple()
    }
    return v
}

class FlowRow(
    ctx: Context,
    private val hGapDp: Int = 6,
    private val vGapDp: Int = 6
) : ViewGroup(ctx) {
    private val hGap = ctx.dp(hGapDp)
    private val vGap = ctx.dp(vGapDp)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val maxW = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            Int.MAX_VALUE
        } else {
            MeasureSpec.getSize(widthMeasureSpec)
        }
        val availW = (maxW - paddingLeft - paddingRight).coerceAtLeast(0)
        var lineW = 0
        var lineH = 0
        var totalH = paddingTop + paddingBottom
        var maxLineW = 0

        val childWSpec = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            widthMeasureSpec
        } else {
            MeasureSpec.makeMeasureSpec(availW, MeasureSpec.AT_MOST)
        }

        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            measureChild(child, childWSpec, heightMeasureSpec)
            val cw = child.measuredWidth
            val ch = child.measuredHeight
            if (lineW > 0 && lineW + hGap + cw > availW) {
                maxLineW = maxOf(maxLineW, lineW)
                totalH += lineH + vGap
                lineW = cw
                lineH = ch
            } else {
                lineW = if (lineW == 0) cw else lineW + hGap + cw
                lineH = maxOf(lineH, ch)
            }
        }
        if (lineH > 0) {
            maxLineW = maxOf(maxLineW, lineW)
            totalH += lineH
        }
        val finalW = resolveSize(maxLineW + paddingLeft + paddingRight, widthMeasureSpec)
        val finalH = resolveSize(totalH, heightMeasureSpec)
        setMeasuredDimension(finalW, finalH)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val availW = (r - l - paddingLeft - paddingRight).coerceAtLeast(0)
        var x = paddingLeft
        var y = paddingTop
        var lineH = 0

        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            val cw = child.measuredWidth
            val ch = child.measuredHeight
            if (x > paddingLeft && x - paddingLeft + cw > availW) {
                x = paddingLeft
                y += lineH + vGap
                lineH = 0
            }
            child.layout(x, y, x + cw, y + ch)
            x += cw + hGap
            lineH = maxOf(lineH, ch)
        }
    }
}

fun Context.divider(): View = View(this).apply {
    setBackgroundColor(Pal.DIVIDER)
    layoutParams = LinearLayout.LayoutParams(MATCH, dp(1))
}

fun TextView.strike(on: Boolean) {
    paintFlags = if (on) paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
    else paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
}

fun Activity.setupSystemBars(bgColor: Int = Pal.BG) {
    try {
        window.statusBarColor = bgColor
        window.navigationBarColor = bgColor
    } catch (_: Exception) {}
}

fun Context.showKeyboard(view: View) {
    view.requestFocus()
    val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    val show = Runnable {
        imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }
    if (!view.post(show)) {
        imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }
}

fun Context.hideKeyboard(view: View) {
    val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    imm?.hideSoftInputFromWindow(view.windowToken, 0)
}

class SearchableHeader(
    val view: View,
    private val normalRow: View,
    private val searchRow: View,
    private val subTitleRow: View?,
    private val searchInput: EditText,
    private val clearBtn: View,
    private val onSearchOpened: (() -> Unit)?,
    private val onSearchClosed: (() -> Unit)?
) {
    var isSearchOpen: Boolean = false
        private set

    val query: String
        get() = searchInput.text.toString()

    fun openSearch() {
        if (isSearchOpen) return
        isSearchOpen = true
        normalRow.visibility = View.GONE
        subTitleRow?.visibility = View.GONE
        searchRow.visibility = View.VISIBLE
        searchInput.requestFocus()
        view.context.showKeyboard(searchInput)
        onSearchOpened?.invoke()
    }

    fun closeSearch(): Boolean {
        if (!isSearchOpen) return false
        isSearchOpen = false
        view.context.hideKeyboard(searchInput)
        searchInput.text.clear()
        searchRow.visibility = View.GONE
        normalRow.visibility = View.VISIBLE
        subTitleRow?.visibility = View.VISIBLE
        onSearchClosed?.invoke()
        return true
    }

    fun clearQuery() {
        searchInput.text.clear()
    }

    fun setQuery(q: String) {
        searchInput.setText(q)
        searchInput.setSelection(q.length)
    }
}

fun Activity.searchableHeader(
    title: String,
    color: Int,
    back: Boolean = false,
    hint: String = "Поиск по задачам",
    onSearchOpen: (() -> Unit)? = null,
    onSearchClose: (() -> Unit)? = null,
    onQueryChange: ((String) -> Unit)? = null,
    menu: ((View) -> Unit)? = null
): SearchableHeader {
    setupSystemBars()
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    val normalTop = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(6), dp(8), dp(4))
    }
    if (back) {
        normalTop.addView(icon(R.drawable.ic_back, Pal.TEXT) { finish() })
        normalTop.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
    } else {
        val t = label(title, 28f, color, true).apply { setPadding(dp(20), dp(16), dp(8), dp(10)) }
        normalTop.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
    }

    var subTitleView: View? = null
    if (back) {
        subTitleView = label(title, 28f, color, true).apply { setPadding(dp(20), dp(4), dp(20), dp(12)) }
    }

    val searchTop = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(6), dp(8), dp(6))
        visibility = View.GONE
    }

    val searchEdit = EditText(this).apply {
        this.hint = hint
        setTextColor(Pal.TEXT)
        setHintTextColor(Pal.SYNTAX)
        textSize = 15.5f
        background = null
        setSingleLine(true)
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        setPadding(dp(8), 0, dp(8), 0)
    }

    val clearBtn = icon(R.drawable.ic_close, Pal.DIM, box = 36, pad = 8) {
        searchEdit.text.clear()
        searchEdit.requestFocus()
        showKeyboard(searchEdit)
    }.apply {
        visibility = View.GONE
    }

    val searchBox = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = roundStrokeBg(Pal.CARD, Pal.DIVIDER, 1f, 10)
        setPadding(dp(8), 0, dp(4), 0)
    }
    val searchIconInside = ImageView(this).apply {
        setImageResource(R.drawable.ic_search)
        setColorFilter(Pal.SYNTAX)
        layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
            setMargins(dp(4), 0, 0, 0)
        }
    }
    searchBox.addView(searchIconInside)
    searchBox.addView(searchEdit, LinearLayout.LayoutParams(0, MATCH, 1f))
    searchBox.addView(clearBtn)

    lateinit var headerObj: SearchableHeader
    val backFromSearch = icon(R.drawable.ic_back, Pal.TEXT) {
        headerObj.closeSearch()
    }
    searchTop.addView(backFromSearch)
    searchTop.addView(searchBox, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
        marginEnd = dp(8)
    })

    headerObj = SearchableHeader(
        view = col,
        normalRow = normalTop,
        searchRow = searchTop,
        subTitleRow = subTitleView,
        searchInput = searchEdit,
        clearBtn = clearBtn,
        onSearchOpened = onSearchOpen,
        onSearchClosed = onSearchClose
    )

    val searchBtn = icon(R.drawable.ic_search, Pal.DIM) {
        headerObj.openSearch()
    }
    normalTop.addView(searchBtn)
    if (menu != null) normalTop.addView(icon(R.drawable.ic_more, Pal.DIM) { v -> menu(v) })

    col.addView(normalTop)
    if (subTitleView != null) col.addView(subTitleView)
    col.addView(searchTop)
    col.addView(divider())

    searchEdit.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            val hasText = !s.isNullOrEmpty()
            clearBtn.visibility = if (hasText) View.VISIBLE else View.GONE
            onQueryChange?.invoke(s?.toString().orEmpty())
        }
        override fun afterTextChanged(s: Editable?) {}
    })

    searchEdit.setOnEditorActionListener { _, actionId, _ ->
        if (actionId == EditorInfo.IME_ACTION_SEARCH) {
            hideKeyboard(searchEdit)
            true
        } else false
    }

    return headerObj
}

fun Activity.header(title: String, color: Int, back: Boolean, menu: ((View) -> Unit)? = null): View {
    setupSystemBars()
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val top = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(6), dp(8), dp(4))
    }
    if (back) {
        top.addView(icon(R.drawable.ic_back, Pal.TEXT) { finish() })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
    } else {
        val t = label(title, 28f, color, true).apply { setPadding(dp(20), dp(16), dp(8), dp(10)) }
        top.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
    }
    if (menu != null) top.addView(icon(R.drawable.ic_more, Pal.DIM) { v -> menu(v) })
    col.addView(top)
    if (back) {
        col.addView(label(title, 28f, color, true).apply { setPadding(dp(20), dp(4), dp(20), dp(12)) })
    }
    col.addView(divider())
    return col
}

data class PaperMenuItem(
    val title: String,
    val iconRes: Int? = null,
    val isDividerAfter: Boolean = false,
    val onClick: () -> Unit
)

fun Activity.showPaperMenu(
    anchor: View,
    items: List<PaperMenuItem>,
    alignRight: Boolean = true,
    /** Крупный вариант (главное меню): скругление 18dp, текст 17sp, разделители с отступом. */
    large: Boolean = false
) {
    val context = this
    val popup = PopupWindow(context)

    val container = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = if (large) roundStrokeBg(Pal.CARD, Pal.CARD_STROKE, 1f, 18)
        else roundStrokeBg(Pal.CARD, Pal.DIVIDER, 1f, 10)
        setPadding(dp(6), dp(6), dp(6), dp(6))
    }

    val outValue = TypedValue()
    context.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)

    for (item in items) {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setBackgroundResource(outValue.resourceId)
            if (large) setPadding(dp(16), dp(15), dp(22), dp(15))
            else setPadding(dp(12), dp(10), dp(16), dp(10))
            setOnClickListener {
                popup.dismiss()
                item.onClick()
            }
        }

        if (item.iconRes != null) {
            val iv = ImageView(context).apply {
                setImageResource(item.iconRes)
                setColorFilter(Pal.DIM)
            }
            val iconSize = if (large) 22 else 20
            row.addView(iv, LinearLayout.LayoutParams(dp(iconSize), dp(iconSize)).apply {
                marginEnd = dp(if (large) 16 else 12)
            })
        }

        val tv = TextView(context).apply {
            text = item.title
            textSize = if (large) 17f else 14.5f
            setTextColor(Pal.TEXT)
            typeface = Pal.FONT_MEDIUM
        }
        row.addView(tv, LinearLayout.LayoutParams(WRAP, WRAP))

        container.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))

        if (item.isDividerAfter) {
            val div = View(context).apply {
                setBackgroundColor(Pal.DIVIDER)
            }
            container.addView(div, LinearLayout.LayoutParams(MATCH, dp(1)).apply {
                topMargin = dp(4)
                bottomMargin = dp(4)
                if (large) {
                    leftMargin = dp(10)
                    rightMargin = dp(10)
                }
            })
        }
    }

    popup.contentView = container
    popup.isFocusable = true
    popup.isOutsideTouchable = true
    popup.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
        popup.elevation = 0f
    }

    container.measure(
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
    )
    val width = container.measuredWidth.coerceAtLeast(dp(if (large) 250 else 190))
    popup.width = width
    popup.height = WRAP

    val xOffset = if (alignRight) -width + anchor.width - dp(12) else 0
    popup.showAsDropDown(anchor, xOffset, dp(4))
}

/** Подсвечивает все вхождения запроса (без «#») цветом и жирным начертанием. */
fun highlightMatches(text: String, query: String, color: Int = Pal.LINK_BLUE): CharSequence {
    val q = query.trim().removePrefix("#")
    if (q.isEmpty()) return text
    val sp = android.text.SpannableString(text)
    var i = text.indexOf(q, 0, ignoreCase = true)
    while (i >= 0) {
        val end = i + q.length
        sp.setSpan(android.text.style.ForegroundColorSpan(color), i, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sp.setSpan(android.text.style.StyleSpan(Typeface.BOLD), i, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        i = text.indexOf(q, end, ignoreCase = true)
    }
    return sp
}


/** Чипс параметра («Сегодня ×», «+ Повтор»): активный — синий, неактивный — серый; [onClear] добавляет крестик. */
fun Context.paramChip(
    text: String, active: Boolean, leadIcon: Int? = null, trailIcon: Int? = null, leadView: View? = null,
    onClear: (() -> Unit)? = null, onClick: () -> Unit
): View {
    val fg = if (active) Pal.TASK_CHIP_TEXT else Pal.SEG_TEXT
    return LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = roundBg(if (active) Pal.TASK_CHIP_BG else Pal.TASK_CARD, 12)
        setPadding(dp(12), 0, dp(if (onClear != null) 4 else 12), 0)
        minimumHeight = dp(36)
        isClickable = true
        setOnClickListener { onClick() }
        if (leadView != null) addView(leadView, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(6) })
        if (leadIcon != null) addView(ImageView(context).apply {
            setImageResource(leadIcon)
            setColorFilter(fg)
        }, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(6) })
        addView(label(text, 14.5f, fg).apply { typeface = if (active) Pal.FONT_MEDIUM_BOLD else Pal.FONT_MEDIUM })
        if (trailIcon != null) addView(ImageView(context).apply {
            setImageResource(trailIcon)
            setColorFilter(fg)
        }, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(4) })
        if (onClear != null) addView(icon(R.drawable.ic_close, fg, box = 28, pad = 8) { onClear() })
    }
}
