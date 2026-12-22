package com.todomd

import android.app.Activity
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.todomd.data.MedicalCardEntity

/** Окно «Медицинские данные»: полис, рост/вес, группа крови с выбором из списка, аллергии. */
object MedCardEditor {

    /** Группы крови: международный формат и расшифровка. */
    private val BLOOD = listOf(
        "O (I) Rh+" to "Первая положительная", "O (I) Rh-" to "Первая отрицательная",
        "A (II) Rh+" to "Вторая положительная", "A (II) Rh-" to "Вторая отрицательная",
        "B (III) Rh+" to "Третья положительная", "B (III) Rh-" to "Третья отрицательная",
        "AB (IV) Rh+" to "Четвёртая положительная", "AB (IV) Rh-" to "Четвёртая отрицательная"
    )

    fun show(act: Activity, card: MedicalCardEntity, onSave: (MedicalCardEntity) -> Unit) {
        val policy = fieldInput(act, "Введите номер полиса", card.policy, number = true)
        val height = fieldInput(act, "Рост", card.height, number = true, decimal = true)
        val weight = fieldInput(act, "Вес", card.weight, number = true, decimal = true)
        val allergies = fieldInput(act, "Лекарства, продукты, реакции", card.allergies)
        var blood = card.blood

        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(act.dp(24), act.dp(8), act.dp(24), act.dp(24))
        }
        col.addView(act.label("Медицинские данные", 26f, Pal.TEXT, bold = true))
        col.addView(act.label("ОСНОВНОЕ", 12f, Pal.DIM, bold = true).apply { letterSpacing = 0.05f },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = act.dp(18); bottomMargin = act.dp(6) })

        fun section(title: String, view: View) {
            col.addView(act.label(title, 16f, Pal.TEXT, bold = true),
                LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = act.dp(14); bottomMargin = act.dp(8) })
            col.addView(view, LinearLayout.LayoutParams(MATCH, WRAP))
        }

        val policyBox = stroked(act, policy, hintRight = "16 цифр")
        section("Полис ОМС", policyBox)

        val hw = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        val hBox = stroked(act, height, suffix = "см")
        val wBox = stroked(act, weight, suffix = "кг")
        hw.addView(hBox, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = act.dp(6) })
        hw.addView(wBox, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = act.dp(6) })
        section("Рост и вес", hw)

        // Группа крови: триггер и раскрывающийся список
        val bloodText = act.label("", 16f, Pal.TEXT)
        val list = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = act.roundBg(Pal.TASK_CARD, 14)
            setPadding(act.dp(10), act.dp(14), act.dp(10), act.dp(10))
            visibility = View.GONE
        }
        fun paintBlood() {
            bloodText.text = blood.ifBlank { "Выберите группу крови" }
            bloodText.setTextColor(if (blood.isBlank()) Pal.DIM else Pal.TEXT)
        }
        val toggle = { list.visibility = if (list.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        val trigger = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = act.roundStrokeBg(Pal.TASK_CARD, Pal.CARD_STROKE, 1f, 12)
            setPadding(act.dp(16), act.dp(15), act.dp(16), act.dp(15))
            isClickable = true
            setOnClickListener { toggle() }
            addView(bloodText, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(act.label("Выбрать ›", 14f, Pal.LINK_BLUE, bold = true))
        }
        val head = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(act.dp(6), 0, 0, act.dp(8)) }
        head.addView(act.label("МЕЖДУНАРОДНЫЙ ФОРМАТ", 10.5f, Pal.DIM), LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(act.label("РАСШИФРОВКА", 10.5f, Pal.DIM), LinearLayout.LayoutParams(0, WRAP, 1.15f))
        list.addView(head)
        for ((code, decode) in BLOOD) {
            list.addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = act.roundStrokeBg(Pal.TASK_CARD, Pal.BLUE, 1f, 8)
                setPadding(act.dp(10), act.dp(8), act.dp(10), act.dp(8))
                isClickable = true
                setOnClickListener { blood = code; paintBlood(); list.visibility = View.GONE }
                addView(act.label(code, 13.5f, Pal.TEXT), LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(View(act).apply { setBackgroundColor(Pal.SYNTAX) }, LinearLayout.LayoutParams(act.dp(1), act.dp(18)))
                addView(act.label(decode, 13f, Pal.SEG_TEXT).apply { setPadding(act.dp(12), 0, 0, 0) },
                    LinearLayout.LayoutParams(0, WRAP, 1.15f))
                addView(act.icon(R.drawable.ic_chevron_right, Pal.LINK_BLUE, box = 16, pad = 0))
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = act.dp(6) })
        }
        val bloodWrap = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(trigger, LinearLayout.LayoutParams(MATCH, WRAP))
            addView(list, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = act.dp(6) })
        }
        paintBlood()
        section("Группа крови и резус-фактор", bloodWrap)
        section("Аллергии", stroked(act, allergies))

        col.addView(act.label("Можно оставить поля пустыми и дополнить их позже.", 14f, Pal.DIM).apply {
            background = act.roundStrokeBg(Pal.TASK_CARD, Pal.CARD_STROKE, 1f, 12)
            setPadding(act.dp(16), act.dp(14), act.dp(16), act.dp(14))
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = act.dp(18) })

        val panel = PaperModal.bottomPanel(act, ScrollView(act).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(col)
        }, heightFraction = 0.94f, withHandle = false)

        fun button(text: String, primary: Boolean, onClick: () -> Unit): TextView = act.label(text, 16f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = if (primary) act.roundBg(Pal.BLUE_BTN, 14) else act.roundStrokeBg(Pal.TASK_CARD, Pal.CARD_STROKE, 1f, 14)
            foreground = act.ripple()
            isClickable = true
            setOnClickListener { onClick() }
        }
        col.addView(button("Сохранить", true) {
            val digits = policy.edit.text.toString().filter { it.isDigit() }
            val raw = policy.edit.text.toString().trim()
            val problem = when {
                raw.isNotEmpty() && (digits.length != 16 || raw.any { !it.isDigit() && it != ' ' }) -> policy to "Полис: нужно 16 цифр"
                !isNumber(height.edit) -> height to "Рост должен быть числом"
                !isNumber(weight.edit) -> weight to "Вес должен быть числом"
                else -> null
            }
            listOf(policy, height, weight).forEach { it.box.background = act.roundStrokeBg(Pal.TASK_CARD, Pal.CARD_STROKE, 1f, 12) }
            if (problem != null) {
                problem.first.box.background = act.roundStrokeBg(Pal.TASK_CARD, Pal.RED, 1f, 12)
                act.paperToast(problem.second)
                return@button
            }
            onSave(
                MedicalCardEntity(
                    policy = digits.chunked(4).joinToString(" "),
                    blood = blood,
                    height = height.edit.text.toString().trim(),
                    weight = weight.edit.text.toString().trim(),
                    allergies = allergies.edit.text.toString().trim()
                )
            )
            panel.dismiss()
        }, LinearLayout.LayoutParams(MATCH, act.dp(52)).apply { topMargin = act.dp(20) })
        col.addView(button("Отмена", false) { panel.dismiss() },
            LinearLayout.LayoutParams(MATCH, act.dp(52)).apply { topMargin = act.dp(12) })
    }

    private class Field(val edit: EditText, var box: View = edit)

    private fun isNumber(e: EditText): Boolean {
        val s = e.text.toString().trim().replace(',', '.')
        return s.isEmpty() || s.toDoubleOrNull() != null
    }

    private fun fieldInput(act: Activity, hint: String, value: String, number: Boolean = false, decimal: Boolean = false): Field {
        val e = act.medInput(hint, value).apply {
            background = null
            setPadding(0, 0, 0, 0)
            if (number) inputType = if (decimal) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            else InputType.TYPE_CLASS_PHONE
        }
        return Field(e)
    }

    /** Обводка вокруг поля с необязательной серой подсказкой справа или суффиксом (см, кг). */
    private fun stroked(act: Activity, field: Field, hintRight: String? = null, suffix: String? = null): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = act.roundStrokeBg(Pal.TASK_CARD, Pal.CARD_STROKE, 1f, 12)
            setPadding(act.dp(16), act.dp(15), act.dp(16), act.dp(15))
            addView(field.edit, LinearLayout.LayoutParams(0, WRAP, 1f))
            suffix?.let { addView(act.label(it, 15f, Pal.SEG_TEXT)) }
            hintRight?.let { addView(act.label(it, 14f, Pal.DIM)) }
        }
        field.box = box
        return box
    }
}
