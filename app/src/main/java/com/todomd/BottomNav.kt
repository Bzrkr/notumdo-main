package com.todomd

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

enum class BottomTab(val label: String, val iconRes: Int) {
    HOME("Главная", R.drawable.ic_nav_home),
    CALENDAR("Календарь", R.drawable.ic_nav_calendar),
    FILES("Файлы", R.drawable.ic_nav_files),
    PROFILE("Настройки", R.drawable.ic_nav_settings)
}

/** Плавающая нижняя навигация; общая для главного экрана и экрана поиска. */
class BottomNavBar(ctx: Context, private val onSelect: (BottomTab) -> Unit) {

    private class Item(
        val root: LinearLayout,
        val icon: ImageView,
        val label: TextView,
        val activeBg: GradientDrawable
    )

    private val items = LinkedHashMap<BottomTab, Item>()

    val view: LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = ctx.roundBg(Pal.NAV_BG, 32)
        elevation = ctx.dp(10).toFloat()
        setPadding(ctx.dp(5), ctx.dp(5), ctx.dp(5), ctx.dp(5))
    }

    init {
        BottomTab.values().forEach { tab ->
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(ctx.dp(4), ctx.dp(6), ctx.dp(4), ctx.dp(6))
                setOnClickListener { onSelect(tab) }
            }
            val iv = ImageView(ctx).apply {
                setImageResource(tab.iconRes)
                layoutParams = LinearLayout.LayoutParams(ctx.dp(22), ctx.dp(22))
            }
            val tv = ctx.label(tab.label, 11f, Pal.DIM).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                isSingleLine = true
                setPadding(0, ctx.dp(3), 0, 0)
            }
            col.addView(iv)
            col.addView(tv)
            items[tab] = Item(col, iv, tv, ctx.roundBg(Pal.NAV_ACTIVE, 28))
            view.addView(col, LinearLayout.LayoutParams(0, MATCH, 1f))
        }
    }

    fun select(tab: BottomTab) {
        items.forEach { (t, it) ->
            val active = t == tab
            it.root.background = if (active) it.activeBg else null
            val color = if (active) Pal.BLUE else Pal.DIM
            it.icon.setColorFilter(color)
            it.label.setTextColor(color)
            it.label.typeface = if (active) Pal.FONT_MEDIUM_BOLD else Typeface.DEFAULT
        }
    }
}
