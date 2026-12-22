package com.todomd

import android.content.Context
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout

/** Подпись над полем формы медкарты. */
fun Context.medFieldLabel(text: String): View = label(text, 15f, Pal.TEXT).apply {
    setPadding(dp(2), 0, 0, dp(8))
}

/** Поле ввода формы медкарты: тёмная скруглённая плашка, подсказка серым. */
fun Context.medInput(hint: String, value: String = "", multiline: Boolean = false): EditText = EditText(this).apply {
    this.hint = hint
    setText(value)
    setTextColor(Pal.TEXT)
    setHintTextColor(Pal.DIM)
    textSize = 16f
    background = roundBg(Pal.TASK_CARD, 12)
    setPadding(dp(16), dp(14), dp(16), dp(14))
    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
        (if (multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
    if (!multiline) setSingleLine(true)
}

/** Подпись и поле одной колонкой. */
fun Context.medField(labelText: String, input: EditText): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    addView(medFieldLabel(labelText))
    addView(input, LinearLayout.LayoutParams(MATCH, WRAP))
}
