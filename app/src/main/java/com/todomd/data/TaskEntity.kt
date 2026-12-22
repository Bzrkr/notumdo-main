package com.todomd.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.todomd.Folder
import com.todomd.RUnit
import com.todomd.Repeat
import com.todomd.Step
import com.todomd.Tags
import com.todomd.Task
import com.todomd.TaskAttachment
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime

@Entity(
    tableName = "tasks",
    indices = [
        Index(value = ["folder"]),
        Index(value = ["fromId"]),
        Index(value = ["folder", "listId"]),
        Index(value = ["folder", "due"]),
        Index(value = ["folder", "starred"])
    ]
)
data class TaskEntity(
    @PrimaryKey val id: String,
    val folder: Folder,
    val title: String,
    val due: LocalDate? = null,
    val remindAt: LocalDateTime? = null,
    val starred: Boolean = false,
    val repeatUnit: RUnit? = null,
    val repeatInterval: Int = 1,
    val repeatDays: Set<Int> = emptySet(),
    val repeatUntil: LocalDate? = null,
    val repeatCount: Int? = null,
    val created: LocalDateTime = LocalDateTime.now(),
    val completed: LocalDateTime? = null,
    val fromId: String? = null,
    val stepsRaw: String = "",
    val note: String = "",
    val tagsRaw: String = "",
    val sortOrder: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
    val listId: String? = null,
    val attachmentsRaw: String = ""
) {
    fun toTask(): Task {
        val repeat = repeatUnit?.let { u ->
            Repeat(
                unit = u,
                interval = repeatInterval,
                days = repeatDays,
                until = repeatUntil,
                count = repeatCount
            )
        }
        val steps = parseSteps(stepsRaw)
        val attachments = parseAttachments(attachmentsRaw)
        return Task(
            id = id,
            title = title,
            due = due,
            remindAt = remindAt,
            starred = starred,
            repeat = repeat,
            created = created,
            completed = completed,
            from = fromId,
            steps = steps,
            note = note,
            listId = listId,
            attachments = attachments
        )
    }

    companion object {
        fun fromTask(task: Task, folder: Folder): TaskEntity {
            val r = task.repeat
            return TaskEntity(
                id = task.id,
                folder = folder,
                title = task.title,
                due = task.due,
                remindAt = task.remindAt,
                starred = task.starred,
                repeatUnit = r?.unit,
                repeatInterval = r?.interval ?: 1,
                repeatDays = r?.days ?: emptySet(),
                repeatUntil = r?.until,
                repeatCount = r?.count,
                created = task.created,
                completed = task.completed,
                fromId = task.from,
                stepsRaw = formatSteps(task.steps),
                note = task.note,
                tagsRaw = Tags.extract(task.title, task.note).joinToString(","),
                updatedAt = System.currentTimeMillis(),
                listId = task.listId,
                attachmentsRaw = formatAttachments(task.attachments)
            )
        }

        fun formatSteps(steps: List<Step>): String =
            steps.filter { it.text.isNotBlank() }
                .joinToString("\n") { (if (it.done) "[x] " else "[ ] ") + it.text.replace("\n", " ") }

        fun parseSteps(raw: String): MutableList<Step> {
            if (raw.isBlank()) return mutableListOf()
            return raw.lines().mapNotNull { line ->
                val l = line.trim()
                when {
                    l.startsWith("[x] ") -> Step(l.substring(4), true)
                    l.startsWith("[ ] ") -> Step(l.substring(4), false)
                    l.isNotEmpty() -> Step(l, false)
                    else -> null
                }
            }.toMutableList()
        }

        fun formatAttachments(list: List<TaskAttachment>): String {
            if (list.isEmpty()) return ""
            val arr = JSONArray()
            for (a in list) {
                arr.put(
                    JSONObject().apply {
                        put("uri", a.uri)
                        put("name", a.name)
                        put("mime", a.mime)
                        put("size", a.sizeBytes)
                    }
                )
            }
            return arr.toString()
        }

        fun parseAttachments(raw: String): MutableList<TaskAttachment> {
            if (raw.isBlank()) return mutableListOf()
            return runCatching {
                val arr = JSONArray(raw)
                val out = mutableListOf<TaskAttachment>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val name = o.optString("name").trim()
                    if (name.isNotEmpty()) {
                        out.add(
                            TaskAttachment(
                                uri = o.optString("uri"),
                                name = name,
                                mime = o.optString("mime"),
                                sizeBytes = o.optLong("size", 0L).coerceAtLeast(0L)
                            )
                        )
                    }
                }
                out
            }.getOrElse { mutableListOf() }
        }

        fun countAttachments(raw: String): Int {
            val len = raw.length
            if (len < 2) return 0
            var depth = 0
            var inString = false
            var escaped = false
            var objects = 0
            for (i in 0 until len) {
                val c = raw[i]
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (c == '\\') {
                        escaped = true
                    } else if (c == '"') {
                        inString = false
                    }
                    continue
                }
                when (c) {
                    '"' -> inString = true
                    '{' -> {
                        if (depth == 1) objects++
                        depth++
                    }
                    '}' -> depth--
                    '[' -> depth++
                    ']' -> depth--
                }
            }
            return objects
        }
    }
}
