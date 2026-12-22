package com.todomd

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Чипс вкладки папки: общий для главного экрана и «Предпросмотра вкладки». */
object FolderTabs {

    /** Подложка активной вкладки: цвет папки поверх фона панели (~24%). */
    fun activeBg(color: Int): Int {
        val a = 0.24f
        fun ch(c: Int, b: Int) = (c * a + b * (1 - a)).toInt()
        return Color.rgb(
            ch(Color.red(color), Color.red(Pal.SEG_BG)),
            ch(Color.green(color), Color.green(Pal.SEG_BG)),
            ch(Color.blue(color), Color.blue(Pal.SEG_BG))
        )
    }

    /**
     * Размеры чипса под экран: на узких экранах и при крупном шрифте/масштабе интерфейса
     * (Honor, Xiaomi и т.п.) отступы и текст уменьшаются, чтобы вкладки помещались.
     */
    private fun compactLevel(ctx: Context): Int {
        val cfg = ctx.resources.configuration
        val widthDp = cfg.screenWidthDp
        val load = cfg.fontScale * (if (widthDp in 1..399) 400f / widthDp else 1f)
        return when {
            load > 1.25f || widthDp in 1..359 -> 2
            load > 1.05f || widthDp in 1..411 -> 1
            else -> 0
        }
    }

    fun chip(
        ctx: Context,
        name: String,
        selected: Boolean,
        color: Int,
        textSp: Float = 15.5f
    ): LinearLayout {
        val level = compactLevel(ctx)
        val sp = textSp - level * 1f
        val padStart = 16 - level * 3
        val padEnd = 18 - level * 3
        val iconDp = 18 - level * 2
        val isAll = name == ListStore.FOLDER_ALL
        val accent = if (isAll) Pal.SEG_ACTIVE_TEXT else color
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(ctx.dp(padStart), 0, ctx.dp(padEnd), 0)
            if (selected) background = ctx.roundBg(if (isAll) Pal.SEG_ACTIVE_BG else activeBg(color), 21)
            if (selected) {
                addView(ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_folder)
                    setColorFilter(accent)
                }, LinearLayout.LayoutParams(ctx.dp(iconDp), ctx.dp(iconDp)).apply { marginEnd = ctx.dp(7 - level) })
            }
            addView(TextView(ctx).apply {
                text = name
                textSize = sp
                setTextColor(if (selected) accent else Pal.SEG_TEXT)
                typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                isSingleLine = true
            })
        }
    }
}
