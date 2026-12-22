package com.todomd

import android.content.Context
import kotlinx.coroutines.asCoroutineDispatcher
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Тип сообщения в «Потоке задачи». */
enum class StreamKind { TEXT, FILE, IMAGE, VOICE }

/**
 * Сообщение потока. Для файлов/фото/голоса [path] — файл в папке вложений,
 * для фото [text] — подпись, для голоса [levels] — уровни громкости для волны (0..1).
 */
data class StreamMsg(
    val id: String = newId(),
    val kind: StreamKind,
    val text: String = "",
    val path: String = "",
    val name: String = "",
    val mime: String = "",
    val sizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val levels: List<Float> = emptyList(),
    val time: Long = System.currentTimeMillis()
) {
    val isAttachment: Boolean get() = kind == StreamKind.FILE || kind == StreamKind.IMAGE

    fun toAttachment(): TaskAttachment = TaskAttachment(path, name, mime, sizeBytes)

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("kind", kind.name)
        if (text.isNotEmpty()) put("text", text)
        if (path.isNotEmpty()) put("path", path)
        if (name.isNotEmpty()) put("name", name)
        if (mime.isNotEmpty()) put("mime", mime)
        if (sizeBytes > 0) put("size", sizeBytes)
        if (durationMs > 0) put("dur", durationMs)
        if (levels.isNotEmpty()) put("levels", JSONArray().apply { levels.forEach { put((it * 100).toInt()) } })
        put("time", time)
    }

    companion object {
        fun fromJson(o: JSONObject): StreamMsg? = runCatching {
            val lv = o.optJSONArray("levels")
            StreamMsg(
                id = o.optString("id", newId()),
                kind = StreamKind.valueOf(o.getString("kind")),
                text = o.optString("text"),
                path = o.optString("path"),
                name = o.optString("name"),
                mime = o.optString("mime"),
                sizeBytes = o.optLong("size"),
                durationMs = o.optLong("dur"),
                levels = if (lv == null) emptyList() else (0 until lv.length()).map { lv.optInt(it) / 100f },
                time = o.optLong("time", System.currentTimeMillis())
            )
        }.getOrNull()

        fun fromAttachment(a: TaskAttachment, time: Long): StreamMsg = StreamMsg(
            kind = if (a.isImage) StreamKind.IMAGE else StreamKind.FILE,
            path = a.uri, name = a.name, mime = a.mime, sizeBytes = a.sizeBytes, time = time
        )
    }
}

/** Поток подзадачи: описание (подзаголовок строки) и сообщения. */
class StepStream(var note: String = "", val msgs: MutableList<StreamMsg> = mutableListOf()) {
    val commentsCount: Int get() = msgs.count { it.kind == StreamKind.TEXT || it.kind == StreamKind.VOICE }
    val attachmentsCount: Int get() = msgs.count { it.isAttachment }
}

/** Поток задачи + потоки подзадач (ключ — текст подзадачи). */
class TaskStreamData(
    val msgs: MutableList<StreamMsg> = mutableListOf(),
    val steps: MutableMap<String, StepStream> = mutableMapOf()
)

/**
 * Хранение потоков: один JSON-файл на задачу в папке приложения.
 * Подзадачи в .md хранятся строками без id, поэтому поток подзадачи привязан к её тексту
 * и переносится при переименовании через [renameStep].
 */
object TaskStreamStore {

    /** Последовательная запись: сохранения разных экранов не обгоняют друг друга. */
    val io: kotlinx.coroutines.CoroutineDispatcher =
        java.util.concurrent.Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    private fun file(ctx: Context, taskId: String): File {
        val safe = taskId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return File(Store.get(ctx).streamsDir(), "$safe.json")
    }

    @Synchronized
    fun load(ctx: Context, taskId: String): TaskStreamData {
        val f = file(ctx, taskId)
        if (!f.exists()) return TaskStreamData()
        return runCatching {
            val o = JSONObject(f.readText())
            val data = TaskStreamData()
            o.optJSONArray("msgs")?.let { arr ->
                for (i in 0 until arr.length()) StreamMsg.fromJson(arr.getJSONObject(i))?.let { data.msgs.add(it) }
            }
            o.optJSONObject("steps")?.let { so ->
                so.keys().forEach { key ->
                    val sj = so.getJSONObject(key)
                    val st = StepStream(sj.optString("note"))
                    sj.optJSONArray("msgs")?.let { arr ->
                        for (i in 0 until arr.length()) StreamMsg.fromJson(arr.getJSONObject(i))?.let { st.msgs.add(it) }
                    }
                    data.steps[key] = st
                }
            }
            data
        }.getOrDefault(TaskStreamData())
    }

    @Synchronized
    fun save(ctx: Context, taskId: String, data: TaskStreamData) {
        val o = JSONObject()
        o.put("msgs", JSONArray().apply { data.msgs.forEach { put(it.toJson()) } })
        val so = JSONObject()
        data.steps.forEach { (k, st) ->
            if (st.note.isNotBlank() || st.msgs.isNotEmpty()) {
                so.put(k, JSONObject().apply {
                    if (st.note.isNotBlank()) put("note", st.note)
                    put("msgs", JSONArray().apply { st.msgs.forEach { put(it.toJson()) } })
                })
            }
        }
        o.put("steps", so)
        runCatching { file(ctx, taskId).writeText(o.toString()) }
    }

    /** Обновить только ленту задачи (потоки подзадач берутся из файла — их пишет другой экран). */
    fun saveMsgs(ctx: Context, taskId: String, msgs: List<StreamMsg>) {
        val data = load(ctx, taskId)
        data.msgs.clear()
        data.msgs.addAll(msgs)
        save(ctx, taskId, data)
    }

    /** Обновить поток одной подзадачи. */
    fun saveStep(ctx: Context, taskId: String, key: String, note: String, msgs: List<StreamMsg>) {
        if (key.isBlank()) return
        val data = load(ctx, taskId)
        data.steps[key] = StepStream(note, msgs.toMutableList())
        save(ctx, taskId, data)
    }

    /** Удалить поток задачи целиком вместе с файлами (черновик, который так и не сохранили). */
    @Synchronized
    fun delete(ctx: Context, taskId: String) {
        val f = file(ctx, taskId)
        if (!f.exists()) return
        val data = load(ctx, taskId)
        val store = Store.get(ctx)
        (data.msgs + data.steps.values.flatMap { it.msgs }).filter { it.path.isNotEmpty() }
            .forEach { store.deleteAttachmentFile(it.path) }
        f.delete()
    }

    fun renameStep(ctx: Context, taskId: String, oldKey: String, newKey: String) {
        if (oldKey == newKey || oldKey.isBlank() || newKey.isBlank()) return
        val data = load(ctx, taskId)
        val st = data.steps.remove(oldKey) ?: return
        data.steps[newKey] = st
        save(ctx, taskId, data)
    }

    fun removeStep(ctx: Context, taskId: String, key: String) {
        val data = load(ctx, taskId)
        val st = data.steps.remove(key) ?: return
        st.msgs.filter { it.path.isNotEmpty() }.forEach { Store.get(ctx).deleteAttachmentFile(it.path) }
        save(ctx, taskId, data)
    }
}
