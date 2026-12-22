package com.todomd

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * Формат файла задачи (обычный markdown, читается и правится любым редактором):
 *
 * ---
 * due: 2026-11-24
 * starred: true
 * created: 2026-11-28T10:33:12
 * completed: 2026-11-28T11:02:40
 * repeat: week
 * repeat_interval: 1
 * repeat_days: 5
 * repeat_until: 2027-02-26      (или repeat_count: 13)
 * ---
 * # ~~Купить проездной~~        (зачёркнуто, если задача завершена)
 *
 * - [ ] подзадача
 * - [x] выполненная подзадача
 *
 * ## Заметка
 * текст заметки
 */
object Md {

    fun write(t: Task): String {
        val sb = StringBuilder()
        sb.append("---\n")
        t.due?.let { sb.append("due: ").append(it.toString()).append('\n') }
        t.remindAt?.let {
            sb.append("remind: ").append(it.truncatedTo(ChronoUnit.MINUTES).toString()).append('\n')
        }
        if (t.starred) sb.append("starred: true\n")
        sb.append("created: ").append(t.created.truncatedTo(ChronoUnit.SECONDS).toString()).append('\n')
        t.completed?.let {
            sb.append("completed: ").append(it.truncatedTo(ChronoUnit.SECONDS).toString()).append('\n')
        }
        t.from?.let { sb.append("from: ").append(it).append('\n') }
        t.listId?.takeIf { it.isNotBlank() }?.let { sb.append("list: ").append(it).append('\n') }
        t.repeat?.let { r ->
            sb.append("repeat: ").append(r.unit.name.lowercase()).append('\n')
            sb.append("repeat_interval: ").append(r.interval).append('\n')
            if (r.days.isNotEmpty()) {
                sb.append("repeat_days: ").append(r.days.sorted().joinToString(",")).append('\n')
            }
            r.until?.let { sb.append("repeat_until: ").append(it.toString()).append('\n') }
            r.count?.let { sb.append("repeat_count: ").append(it).append('\n') }
        }
        sb.append("---\n")

        val title = t.title.replace('\n', ' ').trim()
        sb.append("# ").append(if (t.completed != null) "~~$title~~" else title).append('\n')

        val steps = t.steps.filter { it.text.isNotBlank() }
        if (steps.isNotEmpty()) {
            sb.append('\n')
            for (s in steps) {
                sb.append(if (s.done) "- [x] " else "- [ ] ")
                    .append(s.text.replace('\n', ' ').trim()).append('\n')
            }
        }
        if (t.note.isNotBlank()) {
            sb.append("\n## Заметка\n").append(t.note.trim()).append('\n')
        }
        if (t.attachments.isNotEmpty()) {
            sb.append("\n## Вложения\n")
            for (att in t.attachments) {
                val safeName = att.name.replace("|", " ").replace('\n', ' ').trim()
                val safeMime = att.mime.replace("|", "").replace('\n', ' ').trim()
                val safeUri = att.uri.replace("|", "").replace('\n', ' ').trim()
                sb.append("- ").append(safeName)
                    .append(" | ").append(safeMime)
                    .append(" | ").append(att.sizeBytes)
                    .append(" | ").append(safeUri)
                    .append('\n')
            }
        }
        return sb.toString()
    }

    fun parse(id: String, text: String): Task {
        val lines = text.replace("\r", "").split('\n')
        val meta = HashMap<String, String>()
        var i = 0
        if (lines.isNotEmpty() && lines[0].trim() == "---") {
            i = 1
            while (i < lines.size && lines[i].trim() != "---") {
                val l = lines[i]
                val k = l.indexOf(':')
                if (k > 0) meta[l.substring(0, k).trim()] = l.substring(k + 1).trim()
                i++
            }
            i++
        }

        var title = ""
        val steps = mutableListOf<Step>()
        val attachments = mutableListOf<TaskAttachment>()
        val note = StringBuilder()
        var section = 0 // 0 = body, 1 = note, 2 = attachments
        while (i < lines.size) {
            val l = lines[i++]
            if (l.startsWith("## Заметка")) {
                section = 1
                continue
            }
            if (l.startsWith("## Вложения")) {
                section = 2
                continue
            }
            when (section) {
                1 -> note.append(l).append('\n')
                2 -> {
                    val trimmed = l.trim()
                    if (trimmed.startsWith("- ")) {
                        val parts = trimmed.removePrefix("- ").split(" | ")
                        val name = parts.getOrNull(0)?.trim().orEmpty()
                        if (name.isNotEmpty()) {
                            attachments.add(
                                TaskAttachment(
                                    name = name,
                                    mime = parts.getOrNull(1)?.trim().orEmpty(),
                                    sizeBytes = parts.getOrNull(2)?.trim()?.toLongOrNull() ?: 0L,
                                    uri = parts.getOrNull(3)?.trim().orEmpty()
                                )
                            )
                        }
                    }
                }
                else -> {
                    when {
                        title.isEmpty() && l.startsWith("# ") ->
                            title = l.substring(2).trim().removePrefix("~~").removeSuffix("~~")
                        l.startsWith("- [ ] ") -> steps.add(Step(l.substring(6), false))
                        l.startsWith("- [x] ") || l.startsWith("- [X] ") -> steps.add(Step(l.substring(6), true))
                    }
                }
            }
        }
        if (title.isEmpty()) title = "Без названия"

        val repeat = meta["repeat"]?.let { u ->
            runCatching {
                Repeat(
                    unit = RUnit.valueOf(u.uppercase()),
                    interval = (meta["repeat_interval"]?.toIntOrNull() ?: 1).coerceAtLeast(1),
                    days = meta["repeat_days"]?.split(',')
                        ?.mapNotNull { it.trim().toIntOrNull() }
                        ?.filter { it in 1..7 }
                        ?.toSet()
                        ?: emptySet(),
                    until = meta["repeat_until"]?.let { LocalDate.parse(it) },
                    count = meta["repeat_count"]?.toIntOrNull()
                )
            }.getOrNull()
        }

        return Task(
            id = id,
            title = title,
            due = meta["due"]?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            remindAt = meta["remind"]?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() },
            starred = meta["starred"] == "true",
            repeat = repeat,
            created = meta["created"]?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
                ?: LocalDateTime.now(),
            completed = meta["completed"]?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() },
            from = meta["from"],
            steps = steps,
            note = note.toString().trim(),
            listId = meta["list"]?.takeIf { it.isNotBlank() },
            attachments = attachments
        )
    }
}
