package com.todomd

import android.content.Context
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView

/** Круглая цветная подложка с эмодзи пользовательского списка; единый вид везде, как на главной. */
object ListIcon {

    fun create(ctx: Context, list: CustomList?, sizeDp: Int = 42, emojiSp: Float = 20f): FrameLayout =
        create(ctx, list?.icon ?: "📝", list?.iconBgColor() ?: Pal.CHIP_BG, sizeDp, emojiSp)

    fun create(ctx: Context, emoji: String, bgColor: Int, sizeDp: Int = 42, emojiSp: Float = 20f): FrameLayout =
        FrameLayout(ctx).apply {
            layoutParams = android.widget.LinearLayout.LayoutParams(ctx.dp(sizeDp), ctx.dp(sizeDp))
            bind(this, emoji, bgColor, emojiSp)
        }

    /** Перерисовывает уже существующий контейнер (например, кнопку выбора списка). */
    fun bind(box: FrameLayout, emoji: String, bgColor: Int, emojiSp: Float = 20f) {
        val ctx = box.context
        box.removeAllViews()
        box.background = ctx.circleBg(bgColor)
        box.addView(TextView(ctx).apply {
            text = emoji
            textSize = emojiSp
            gravity = Gravity.CENTER
            includeFontPadding = false
        }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
    }
}
