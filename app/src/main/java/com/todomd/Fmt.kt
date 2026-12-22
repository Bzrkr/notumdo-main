package com.todomd

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object Fmt {
    private val ru: Locale = Locale.forLanguageTag("ru")
    private val short = DateTimeFormatter.ofPattern("EEE, d MMM", ru)
    private val long = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", ru)
    private val plainLong = DateTimeFormatter.ofPattern("d MMM yyyy", ru)
    private val dt = DateTimeFormatter.ofPattern("d MMM, HH:mm", ru)
    private val dtLong = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", ru)
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm", ru)
    private val createdFmt = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", ru)
    private val dayNames = arrayOf("пн", "вт", "ср", "чт", "пт", "сб", "вс")

    /** «вт, 24 нояб.» */
    fun date(d: LocalDate, today: LocalDate = LocalDate.now()): String =
        (if (d.year == today.year) short else long).format(d)

    fun dateFull(d: LocalDate): String = plainLong.format(d)

    fun dueWord(d: LocalDate, today: LocalDate = LocalDate.now()): String = when (d) {
        today -> "сегодня"
        today.plusDays(1) -> "завтра"
        today.minusDays(1) -> "вчера"
        else -> date(d, today)
    }

    /** «28 нояб., 11:02» */
    fun dateTime(t: LocalDateTime, currentYear: Int = LocalDate.now().year): String =
        (if (t.year == currentYear) dt else dtLong).format(t)

    fun reminder(t: LocalDateTime, today: LocalDate = LocalDate.now()): String =
        "${dueWord(t.toLocalDate(), today)}, ${timeFmt.format(t)}"

    fun reminderShort(t: LocalDateTime, today: LocalDate = LocalDate.now()): String {
        val d = t.toLocalDate()
        return if (d == today) timeFmt.format(t) else "${dueWord(d, today)}, ${timeFmt.format(t)}"
    }

    fun created(t: LocalDateTime): String = createdFmt.format(t)

    fun ago(t: LocalDateTime): String {
        val now = LocalDateTime.now()
        val m = Duration.between(t, now).toMinutes()
        return when {
            m < 1 -> "несколько секунд назад"
            m < 60 -> "$m мин. назад"
            m < 24 * 60 -> "${m / 60} ч. назад"
            else -> t.toLocalDate().let { if (it.year == now.year) short.format(it) else long.format(it) }
        }
    }

    private val dayMonthUpperFmt = DateTimeFormatter.ofPattern("d MMMM", ru)
    private val shortDayMonthFmt = DateTimeFormatter.ofPattern("d MMM", ru)
    private val weekdayShortDayFmt = DateTimeFormatter.ofPattern("EE, d MMM", ru)

    fun dayMonthUpper(d: LocalDate): String = dayMonthUpperFmt.format(d).uppercase(ru)

    fun groupDivider(d: LocalDate?, today: LocalDate = LocalDate.now()): String {
        if (d == null) return "Без срока"
        val shortDate = shortDayMonthFmt.format(d).trimEnd('.')
        return when (d) {
            today -> "Сегодня, $shortDate"
            today.plusDays(1) -> "Завтра, $shortDate"
            today.minusDays(1) -> "Вчера, $shortDate"
            else -> weekdayShortDayFmt.format(d).replaceFirstChar { it.uppercaseChar() }.trimEnd('.')
        }
    }

    /** Заголовок секции списка: «Сегодня · 2 декабря», «Завтра · 3 декабря», «Ср · 4 декабря». */
    fun sectionTitle(d: LocalDate?, today: LocalDate = LocalDate.now()): String {
        if (d == null) return "Без срока"
        val dm = dayMonthUpperFmt.format(d)
        return when (d) {
            today -> "Сегодня · $dm"
            today.plusDays(1) -> "Завтра · $dm"
            else -> "${dayNames[d.dayOfWeek.value - 1]} · $dm"
        }
    }

    fun timeOnly(t: LocalDateTime): String = timeFmt.format(t)

    fun dueChipLabel(due: LocalDate?, remindAt: LocalDateTime?, today: LocalDate = LocalDate.now()): String {
        if (due == null && remindAt == null) return "Срок"
        val date = due ?: remindAt!!.toLocalDate()
        val base = dueWord(date, today).replaceFirstChar { it.uppercaseChar() }
        return if (remindAt != null) "$base, ${timeFmt.format(remindAt)}" else base
    }

    fun pluralTasks(count: Int): String = "$count ${pluralRu(count, "задача", "задачи", "задач")}"

    fun pluralSubtasks(done: Int, total: Int): String =
        "$done из $total ${pluralRu(total, "подзадачи", "подзадач", "подзадач")}"

    private fun pluralRu(count: Int, one: String, few: String, many: String): String {
        val abs = kotlin.math.abs(count) % 100
        val n1 = abs % 10
        return when {
            abs in 11..19 -> many
            n1 in 2..4 -> few
            n1 == 1 -> one
            else -> many
        }
    }

    fun fileSize(bytes: Long): String {
        if (bytes <= 0L) return "Файл"
        if (bytes < 1024L) return "$bytes B"
        if (bytes < 1024L * 1024L) return "${bytes / 1024L} KB"
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }

    fun repeat(r: Repeat): String {
        val n = r.interval
        val base = when (r.unit) {
            RUnit.DAY -> if (n == 1) "Каждый день" else "Каждые $n дн."
            RUnit.WEEK -> {
                val w = if (n == 1) "Каждую неделю" else "Каждые $n нед."
                if (r.days.isEmpty()) w
                else w + ": " + r.days.sorted().joinToString(", ") { dayNames[(it - 1).coerceIn(0, 6)] }
            }
            RUnit.MONTH -> if (n == 1) "Каждый месяц" else "Каждые $n мес."
            RUnit.YEAR -> if (n == 1) "Каждый год" else "Каждые $n г."
        }
        val u = r.until
        val c = r.count
        return when {
            u != null -> "$base, до ${dateFull(u)}"
            c != null -> "$base, ещё $c раз"
            else -> base
        }
    }
}
