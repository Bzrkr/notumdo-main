package com.todomd

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

enum class RUnit { DAY, WEEK, MONTH, YEAR }

class Step(var text: String, var done: Boolean = false)

/**
 * Правило повтора (как в диалоге «Повтор»): интервал + единица,
 * для недели — дни недели (1 = пн … 7 = вс), окончание: никогда / дата / после N повторов.
 */
class Repeat(
    var unit: RUnit = RUnit.WEEK,
    var interval: Int = 1,
    var days: Set<Int> = emptySet(),
    var until: LocalDate? = null,
    var count: Int? = null
) {
    fun copy() = Repeat(unit, interval, days, until, count)

    private fun after(from: LocalDate): LocalDate {
        val n = interval.toLong()
        return when (unit) {
            RUnit.DAY -> from.plusDays(n)
            RUnit.MONTH -> from.plusMonths(n)
            RUnit.YEAR -> from.plusYears(n)
            RUnit.WEEK -> {
                val validDays = days.filter { it in 1..7 }.toSet()
                if (validDays.isEmpty()) {
                    from.plusWeeks(n)
                } else {
                    var d = from.plusDays(1)
                    while (d.dayOfWeek.value > from.dayOfWeek.value) {
                        if (d.dayOfWeek.value in validDays) return d
                        d = d.plusDays(1)
                    }
                    var m = from.minusDays((from.dayOfWeek.value - 1).toLong()).plusWeeks(n)
                    while (m.dayOfWeek.value !in validDays) m = m.plusDays(1)
                    m
                }
            }
        }
    }

    /** Следующая дата после [base], не раньше [today]; null — повторы закончились. */
    fun nextDate(base: LocalDate, today: LocalDate): LocalDate? {
        var n = after(base)
        var guard = 0
        while (n.isBefore(today) && guard++ < 5000) n = after(n)
        val u = until
        if (u != null && n.isAfter(u)) return null
        val c = count
        if (c != null && c <= 0) return null
        return n
    }
}

data class TaskAttachment(
    val uri: String,
    val name: String,
    val mime: String = "",
    val sizeBytes: Long = 0L
) {
    val isImage: Boolean
        get() = mime.startsWith("image/", ignoreCase = true) ||
            name.endsWith(".jpg", true) ||
            name.endsWith(".jpeg", true) ||
            name.endsWith(".png", true) ||
            name.endsWith(".webp", true)

    val isPdf: Boolean
        get() = mime.equals("application/pdf", ignoreCase = true) ||
            name.endsWith(".pdf", true)
}

class Task(
    val id: String,
    var title: String,
    var due: LocalDate? = null,
    var remindAt: LocalDateTime? = null,
    var starred: Boolean = false,
    var repeat: Repeat? = null,
    var created: LocalDateTime = LocalDateTime.now(),
    var completed: LocalDateTime? = null,
    /** id задачи, из которой автоматически создан этот повтор */
    var from: String? = null,
    val steps: MutableList<Step> = mutableListOf(),
    var note: String = "",
    var listId: String? = null,
    val attachments: MutableList<TaskAttachment> = mutableListOf()
) {
    /** Новая копия для следующего повтора или null, если повтора нет / он закончился. */
    fun next(today: LocalDate): Task? {
        val r = repeat ?: return null
        val nd = r.nextDate(due ?: today, today) ?: return null
        val nr = r.copy()
        val c = nr.count
        if (c != null) nr.count = c - 1
        val nextRemind = remindAt?.let { LocalDateTime.of(nd, it.toLocalTime()) }
        return Task(
            id = newId(),
            title = title,
            due = nd,
            remindAt = nextRemind,
            starred = starred,
            repeat = nr,
            from = id,
            steps = steps.map { Step(it.text, false) }.toMutableList(),
            note = note,
            listId = listId,
            attachments = attachments.map { it.copy() }.toMutableList()
        )
    }
}

private val ID_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")

fun newId(): String = LocalDateTime.now().format(ID_FMT) + "-" + (1000..9999).random()

/** Облегчённая модель задачи для списков. */
data class TaskListItem(
    val id: String,
    val title: String,
    val due: LocalDate? = null,
    val remindAt: LocalDateTime? = null,
    val starred: Boolean = false,
    val completed: LocalDateTime? = null,
    val hasRepeat: Boolean = false,
    val stepsDone: Int = 0,
    val stepsTotal: Int = 0,
    val tags: List<String> = emptyList(),
    val matchSnippet: String? = null,
    val listId: String? = null,
    val notePreview: String = "",
    val attachmentsCount: Int = 0
)
