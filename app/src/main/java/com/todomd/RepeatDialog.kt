package com.todomd

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.PopupMenu
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.TextView
import java.time.LocalDate

/** Диалог «Повтор» (интервал + день недели + окончание), как на скриншоте. */
object RepeatDialog {

    fun show(ctx: Context, cur: Repeat?, base: LocalDate, onDone: (Repeat?) -> Unit) {
        val unitNames = arrayOf("день", "неделя", "месяц", "год")
        val units = RUnit.values()
        var until: LocalDate = cur?.until ?: base.plusMonths(3)
        var endMode = when {
            cur?.until != null -> 1
            cur?.count != null -> 2
            else -> 0
        }
        val days: MutableSet<Int> = (
                if (cur != null && cur.days.isNotEmpty()) cur.days else setOf(base.dayOfWeek.value)
                ).toMutableSet()

        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(24), ctx.dp(8), ctx.dp(24), ctx.dp(8))
        }

        // --- интервал ---
        val intervalEdit = EditText(ctx).apply {
            setText((cur?.interval ?: 1).toString())
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(Pal.TEXT)
            gravity = Gravity.CENTER
            filters = arrayOf(InputFilter.LengthFilter(3))
        }
        // Единица повтора: кнопка с названием выбранного значения («неделя ▾») и меню выбора.
        // Вместо Spinner: на тёмной теме он не показывал выбранное значение.
        var unitIndex = units.indexOf(cur?.unit ?: RUnit.WEEK)
        val unitBtn = ctx.label("", 14f, Pal.TEXT, true).apply {
            background = ctx.roundBg(Pal.CHIP, 10)
            setPadding(ctx.dp(10), ctx.dp(7), ctx.dp(10), ctx.dp(7))
            setSingleLine(true) // слово не переносится по буквам
        }
        fun paintUnit() {
            unitBtn.text = unitNames[unitIndex] + " ▾"
        }
        paintUnit()
        val row1 = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        // подпись занимает остаток строки и при нехватке места сжимается/переносится, а кнопка остаётся целой
        row1.addView(ctx.label("Повторять с интервалом", 14f, Pal.TEXT), LinearLayout.LayoutParams(0, WRAP, 1f))
        row1.addView(intervalEdit, LinearLayout.LayoutParams(ctx.dp(44), WRAP).apply { leftMargin = ctx.dp(6) })
        row1.addView(unitBtn, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
        col.addView(row1)

        // --- дни недели ---
        val daysBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        daysBox.addView(ctx.label("Дни повторения", 15f, Pal.TEXT).apply { setPadding(0, ctx.dp(16), 0, ctx.dp(8)) })
        val chipsRow = LinearLayout(ctx)
        val names = arrayOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")

        fun paint(tv: TextView, on: Boolean) {
            tv.background = ctx.circleBg(if (on) Pal.BLUE else Pal.CHIP)
            tv.setTextColor(if (on) Pal.BG else Pal.BLUE)
        }
        names.forEachIndexed { i, n ->
            val day = i + 1
            val tv = TextView(ctx).apply {
                text = n
                textSize = 12f
                gravity = Gravity.CENTER
            }
            paint(tv, day in days)
            tv.setOnClickListener {
                if (day in days) days.remove(day) else days.add(day)
                paint(tv, day in days)
            }
            chipsRow.addView(tv, LinearLayout.LayoutParams(ctx.dp(36), ctx.dp(36)).apply { rightMargin = ctx.dp(6) })
        }
        daysBox.addView(chipsRow)
        col.addView(daysBox)
        daysBox.visibility = if (unitIndex == 1) View.VISIBLE else View.GONE
        unitBtn.setOnClickListener { anchor ->
            val pm = PopupMenu(ctx, anchor)
            unitNames.forEachIndexed { i, n -> pm.menu.add(0, i, i, n) }
            pm.setOnMenuItemClickListener { item ->
                unitIndex = item.itemId
                paintUnit()
                // дни недели нужны только для «неделя»
                daysBox.visibility = if (unitIndex == 1) View.VISIBLE else View.GONE
                true
            }
            pm.show()
        }

        // --- окончание ---
        col.addView(ctx.label("Окончание", 15f, Pal.TEXT).apply { setPadding(0, ctx.dp(16), 0, ctx.dp(4)) })

        val r0 = RadioButton(ctx).apply { text = "Никогда" }
        val r1 = RadioButton(ctx).apply { text = "Дата" }
        val r2 = RadioButton(ctx).apply { text = "После" }
        val radios = listOf(r0, r1, r2)

        val dateBtn = ctx.label(Fmt.dateFull(until), 15f, Pal.TEXT).apply {
            background = ctx.roundBg(Pal.CHIP, 8)
            setPadding(ctx.dp(14), ctx.dp(10), ctx.dp(14), ctx.dp(10))
        }
        val countEdit = EditText(ctx).apply {
            setText((cur?.count ?: 13).toString())
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(Pal.TEXT)
            gravity = Gravity.CENTER
            filters = arrayOf(InputFilter.LengthFilter(4))
        }

        fun select(i: Int) {
            endMode = i
            radios.forEachIndexed { k, r -> r.isChecked = k == i }
            dateBtn.alpha = if (i == 1) 1f else 0.4f
            countEdit.alpha = if (i == 2) 1f else 0.4f
        }
        radios.forEachIndexed { k, r -> r.setOnClickListener { select(k) } }

        dateBtn.setOnClickListener {
            DatePickerDialog(
                ctx, android.R.style.Theme_DeviceDefault_Dialog_Alert,
                { _, y, m, d ->
                    until = LocalDate.of(y, m + 1, d)
                    dateBtn.text = Fmt.dateFull(until)
                    select(1)
                },
                until.year, until.monthValue - 1, until.dayOfMonth
            ).show()
        }
        countEdit.setOnClickListener { select(2) }
        countEdit.setOnFocusChangeListener { _, f -> if (f) select(2) }

        val w = ctx.dp(110)
        val e0 = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        e0.addView(r0)
        val e1 = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        e1.addView(r1, LinearLayout.LayoutParams(w, WRAP))
        e1.addView(dateBtn)
        val e2 = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        e2.addView(r2, LinearLayout.LayoutParams(w, WRAP))
        e2.addView(countEdit, LinearLayout.LayoutParams(ctx.dp(64), WRAP))
        e2.addView(ctx.label("повторов", 15f, Pal.DIM).apply { setPadding(ctx.dp(8), 0, 0, 0) })
        col.addView(e0)
        col.addView(e1)
        col.addView(e2)
        select(endMode)

        val b = AlertDialog.Builder(ctx, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Повтор задачи")
            .setView(ScrollView(ctx).also { it.addView(col) })
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Готово") { _, _ ->
                val u = units[unitIndex]
                val interval = (intervalEdit.text.toString().toIntOrNull() ?: 1).coerceAtLeast(1)
                val d: Set<Int> = if (u == RUnit.WEEK) {
                    if (days.isEmpty()) setOf(base.dayOfWeek.value) else days.toSet()
                } else emptySet()
                val cnt = (countEdit.text.toString().toIntOrNull() ?: 1).coerceAtLeast(1)
                onDone(
                    Repeat(
                        unit = u,
                        interval = interval,
                        days = d,
                        until = if (endMode == 1) until else null,
                        count = if (endMode == 2) cnt else null
                    )
                )
            }
        if (cur != null) b.setNeutralButton("Не повторять") { _, _ -> onDone(null) }
        b.show()
    }
}