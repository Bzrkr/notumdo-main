package com.todomd

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.todomd.data.AppDatabase
import com.todomd.data.HomeCounts
import com.todomd.data.TabCounts
import com.todomd.data.TaskDao
import com.todomd.data.TaskEntity
import com.todomd.data.TaskListRow
import com.todomd.reminder.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.LocalDateTime

enum class Folder { PLANNED, DONE, TRASH }

class Store(context: Context) {
    private val app: Context = context.applicationContext
    private val db: AppDatabase = AppDatabase.get(app)
    val dao: TaskDao = db.taskDao()

    private val root: File = app.getExternalFilesDir(null) ?: app.filesDir
    private val attachmentsDir: File = File(root, "attachments")
    private val dirs = mapOf(
        Folder.PLANNED to File(root, "ЗапланированоToDo"),
        Folder.DONE to File(root, "ЗавершеноToDo"),
        Folder.TRASH to File(root, "КорзинаTodo")
    )

    companion object {
        @Volatile
        private var instance: Store? = null

        fun get(context: Context): Store =
            instance ?: synchronized(this) {
                instance ?: Store(context.applicationContext).also { instance = it }
            }

        @Volatile
        private var initialized = false
        private val initMutex = Mutex()

        @Volatile
        private var lastWriteJob: Job? = null
        private val writeLock = Any()

        @Volatile
        private var glanceRefreshJob: Job? = null
        private val glanceLock = Any()

        const val TRASH_RETENTION_DAYS = 30
        private const val TRASH_RETENTION_MS = TRASH_RETENTION_DAYS * 24L * 60 * 60 * 1000
        private const val CLEANUP_INTERVAL_MS = 24L * 60 * 60 * 1000
        private const val GLANCE_DEBOUNCE_MS = 150L

        private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    init {
        if (!initialized) {
            ioScope.launch { ensureReady() }
        }
    }

    private suspend fun ensureReady() {
        if (initialized) return
        initMutex.withLock {
            if (initialized) return
            dirs.values.forEach { it.mkdirs() }
            attachmentsDir.mkdirs()
            migrateFromFilesIfNeeded()
            seedStarterDataIfNeeded()
            initialized = true
            ioScope.launch {
                backfillTagsIfNeeded()
                autoCleanTrashIfNeeded()
            }
        }
    }

    private suspend fun awaitPendingWrites() {
        val job = lastWriteJob
        if (job != null && job.isActive) {
            job.join()
        }
    }

    private fun enqueueWrite(block: suspend () -> Unit): Job {
        synchronized(writeLock) {
            val prev = lastWriteJob
            val next = ioScope.launch {
                if (prev != null && prev.isActive) {
                    runCatching { prev.join() }
                }
                ensureReady()
                runCatching { block() }
            }
            lastWriteJob = next
            return next
        }
    }

    fun dir(f: Folder): File = dirs.getValue(f)
    private fun file(f: Folder, id: String) = File(dir(f), "$id.md")

    suspend fun listMarkdownFiles(f: Folder): List<File> = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        dir(f)
            .listFiles { file -> file.isFile && file.name.endsWith(".md") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    fun exists(id: String, f: Folder): Boolean =
        runBlocking(Dispatchers.IO) {
            ensureReady()
            awaitPendingWrites()
            dao.existsInFolder(id, f)
        }

    suspend fun existsSuspend(id: String, f: Folder): Boolean = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        dao.existsInFolder(id, f)
    }

    private suspend fun migrateFromFilesIfNeeded() {
        if (dao.count() == 0) {
            val entities = mutableListOf<TaskEntity>()
            for ((folder, dir) in dirs) {
                val files = dir.listFiles { x -> x.isFile && x.name.endsWith(".md") } ?: continue
                for (file in files) {
                    val id = file.name.removeSuffix(".md")
                    val task = runCatching { Md.parse(id, file.readText()) }.getOrNull() ?: continue
                    entities.add(TaskEntity.fromTask(task, folder))
                }
            }
            if (entities.isNotEmpty()) {
                dao.insertAll(entities)
            }
        }
    }

    private suspend fun seedStarterDataIfNeeded() {
        val prefs = app.getSharedPreferences("todomd_meta", Context.MODE_PRIVATE)
        if (prefs.getBoolean("starter_seeded_v1", false)) return
        if (dao.count() == 0) {
            val today = LocalDate.now()
            val now = LocalDateTime.now()
            val plannedTasks = listOf(
                // Идеи
                Task(newId(), "Концепт поиска", listId = "ideas", created = now.minusDays(4)),
                Task(newId(), "Реферальная программа", listId = "ideas", created = now.minusDays(3)),
                Task(newId(), "Быстрые виджеты на экран", starred = true, listId = "ideas", created = now.minusDays(2)),
                // Запуск приложения
                Task(newId(), "Макет главной", due = today.plusDays(1), starred = true, listId = "launch", created = now.minusDays(3)),
                Task(newId(), "Прототип", due = today.plusDays(2), listId = "launch", created = now.minusDays(2)),
                Task(newId(), "Проверить сборку релиза", listId = "launch", created = now.minusDays(1)),
                // Медицина
                Task(newId(), "Лор", due = today, remindAt = LocalDateTime.of(today, java.time.LocalTime.of(12, 35)), starred = true, listId = "medicine", created = now.minusDays(2)),
                Task(newId(), "Сдать анализы", listId = "medicine", created = now.minusDays(1)),
                // Рецепты
                Task(newId(), "Круассаны на завтрак", listId = "recipes", created = now.minusDays(3)),
                Task(newId(), "Паста с песто и базиликом", listId = "recipes", created = now.minusDays(1)),
                // Тренировки
                Task(newId(), "Пробежка 5 км", due = today.plusDays(1), listId = "workouts", created = now.minusDays(2)),
                Task(newId(), "Растяжка вечером", listId = "workouts", created = now.minusDays(1)),
                // Входящие (без списка)
                Task(newId(), "Купить проездной", starred = true, created = now.minusHours(8)),
                Task(newId(), "Разобрать заметки за неделю", created = now.minusHours(5)),
                Task(newId(), "Позвонить родителям", due = today, starred = true, created = now.minusHours(3)),
                Task(newId(), "Обновить список покупок", created = now.minusHours(1))
            )
            val doneTasks = listOf(
                Task(newId(), "Настроить шифрование бэкапа", completed = now.minusDays(1), created = now.minusDays(5)),
                Task(newId(), "Проверить напоминания", completed = now.minusHours(14), created = now.minusDays(4)),
                Task(newId(), "Оплатить интернет", completed = now.minusHours(6), created = now.minusDays(3))
            )
            val entities = plannedTasks.map { TaskEntity.fromTask(it, Folder.PLANNED) } +
                doneTasks.map { TaskEntity.fromTask(it, Folder.DONE) }
            dao.insertAll(entities)
            plannedTasks.forEach { writeMdFile(it, Folder.PLANNED) }
            doneTasks.forEach { writeMdFile(it, Folder.DONE) }
        }
        prefs.edit().putBoolean("starter_seeded_v1", true).apply()
    }

    private suspend fun backfillTagsIfNeeded() {
        val prefs = app.getSharedPreferences("todomd_meta", Context.MODE_PRIVATE)
        if (prefs.getBoolean("tags_backfilled_v1", false)) return
        runCatching {
            val all = dao.getAll()
            val updated = all.mapNotNull { e ->
                val computed = Tags.extract(e.title, e.note).joinToString(",")
                if (computed != e.tagsRaw) e.copy(tagsRaw = computed) else null
            }
            if (updated.isNotEmpty()) {
                dao.insertAll(updated)
            }
            prefs.edit().putBoolean("tags_backfilled_v1", true).apply()
        }
    }

    private suspend fun autoCleanTrashIfNeeded() {
        val prefs = app.getSharedPreferences("todomd_meta", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastCleanup = prefs.getLong("last_trash_cleanup", 0L)
        if (now - lastCleanup < CLEANUP_INTERVAL_MS) return
        runCatching {
            val cutoff = now - TRASH_RETENTION_MS
            val expiredIds = dao.getExpiredTrashIds(cutoff)
            for (id in expiredIds) {
                deleteMdFile(Folder.TRASH, id)
                ReminderScheduler.cancel(app, id)
            }
            if (expiredIds.isNotEmpty()) {
                dao.deleteExpiredTrash(cutoff)
            }
            prefs.edit().putLong("last_trash_cleanup", now).apply()
        }
    }

    fun all(f: Folder): List<Task> =
        runBlocking(Dispatchers.IO) {
            ensureReady()
            awaitPendingWrites()
            dao.getByFolder(f).map { it.toTask() }
        }

    suspend fun allEntitiesSuspend(): List<TaskEntity> = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        dao.getAll()
    }

    fun plannedSorted(): List<Task> =
        all(Folder.PLANNED).sortedWith(
            compareBy<Task>({ it.due ?: LocalDate.MAX }, { !it.starred }, { it.created })
        )

    suspend fun plannedListItems(): List<TaskListItem> = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        dao.getPlannedList().map { it.toListItem() }
    }

    suspend fun scheduledListItems(): List<TaskListItem> = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        dao.getScheduledList().map { it.toListItem() }
    }

    suspend fun inboxListItems(): List<TaskListItem> = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        dao.getInboxList().map { it.toListItem() }
    }

    suspend fun starredListItems(): List<TaskListItem> = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        dao.getStarredList().map { it.toListItem() }
    }

    suspend fun listItems(listId: String): List<TaskListItem> = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        dao.getByListId(listId).map { it.toListItem() }
    }

    suspend fun clearListAssignment(listId: String) = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        val affected = dao.getEntitiesByListId(listId)
        dao.clearListId(listId)
        for (e in affected) {
            if (e.folder == Folder.PLANNED || e.folder == Folder.DONE) {
                val t = e.toTask().apply { this.listId = null }
                writeMdFile(t, e.folder)
            }
        }
        changed()
    }

    suspend fun tabCounts(): TabCounts = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        dao.getTabCounts()
    }

    suspend fun homeCounts(): HomeCounts = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        dao.getHomeCounts()
    }

    suspend fun homeSnapshot(): Pair<HomeCounts, List<TaskListItem>> = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        val counts = dao.getHomeCounts()
        val planned = dao.getPlannedList().map { it.toListItem() }
        counts to planned
    }

    suspend fun allTags(): List<String> = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        val unique = HashSet<String>()
        for (raw in dao.getAllTagsRaw()) {
            unique.addAll(Tags.parseRaw(raw))
        }
        unique.sorted()
    }

    suspend fun widgetItems(done: Boolean, limit: Int = 50): List<TaskListItem> = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        val rows = if (done) {
            dao.getDoneListByCompleted(limit, 0)
        } else {
            dao.getPlannedListLimited(limit)
        }
        rows.map { it.toListItem() }
    }

    suspend fun doneTodayListItems(): List<TaskListItem> = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        val todayPrefix = LocalDate.now().toString()
        dao.getDoneTodayList(todayPrefix).map { it.toListItem() }
    }

    suspend fun doneListItems(sort: Int, limit: Int, offset: Int): List<TaskListItem> = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        val rows = when (sort) {
            0 -> dao.getDoneListByDue(limit, offset)
            1 -> dao.getDoneListByCompleted(limit, offset)
            else -> dao.getDoneListByTitle(limit, offset)
        }
        rows.map { it.toListItem() }
    }

    suspend fun trashRows(): List<com.todomd.data.TrashRow> = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        dao.getTrashRows()
    }

    /** Первая строка заметки или первый шаг — для подзаголовка карточки корзины. */
    fun previewLine(note: String, stepsRaw: String): String {
        val n = firstNoteLine(note)
        if (n.isNotBlank()) return n
        return TaskEntity.parseSteps(stepsRaw).firstOrNull()?.text.orEmpty()
    }

    suspend fun trashListItems(limit: Int, offset: Int): List<TaskListItem> = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        dao.getTrashList(limit, offset).map { it.toListItem() }
    }

    private data class SearchMatch(
        val item: TaskListItem,
        val startsWithTitle: Boolean,
        val containsTitle: Boolean
    )

    suspend fun searchListItems(query: String, folder: Folder): List<TaskListItem> = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val rows = dao.getSearchRows(folder)
        val matched = ArrayList<SearchMatch>()
        for (row in rows) {
            val titleMatch = row.title.contains(q, ignoreCase = true)
            var snippet: String? = null
            if (!titleMatch) {
                val matchingStep = findMatchingStep(row.stepsRaw, q)
                if (matchingStep != null) {
                    snippet = "Шаг: $matchingStep"
                } else if (row.note.contains(q, ignoreCase = true)) {
                    snippet = "Заметка: ${extractSnippet(row.note, q)}"
                } else {
                    continue
                }
            }
            val (done, total) = countSteps(row.stepsRaw)
            val item = TaskListItem(
                id = row.id,
                title = row.title,
                due = row.due,
                remindAt = row.remindAt,
                starred = row.starred,
                completed = row.completed,
                hasRepeat = row.hasRepeat,
                stepsDone = done,
                stepsTotal = total,
                tags = Tags.parseRaw(row.tagsRaw),
                matchSnippet = snippet,
                listId = row.listId,
                notePreview = firstNoteLine(row.note),
                attachmentsCount = TaskEntity.countAttachments(row.attachmentsRaw)
            )
            matched.add(
                SearchMatch(
                    item = item,
                    startsWithTitle = titleMatch && row.title.startsWith(q, ignoreCase = true),
                    containsTitle = titleMatch
                )
            )
        }
        if (folder == Folder.DONE) {
            matched.sortWith(
                compareBy<SearchMatch>(
                    { !it.startsWithTitle },
                    { !it.containsTitle }
                ).thenByDescending { it.item.completed ?: LocalDateTime.MIN }
                    .thenByDescending { it.item.due ?: LocalDate.MIN }
            )
        } else {
            matched.sortWith(
                compareBy<SearchMatch>(
                    { !it.startsWithTitle },
                    { !it.containsTitle },
                    { it.item.due ?: LocalDate.MAX },
                    { !it.item.starred }
                )
            )
        }
        matched.map { it.item }
    }

    private fun firstNoteLine(note: String): String {
        if (note.isEmpty()) return ""
        var i = 0
        val len = note.length
        while (i < len) {
            var nl = note.indexOf('\n', i)
            if (nl == -1) nl = len
            var s = i
            var e = nl
            while (s < e && note[s] <= ' ') s++
            while (e > s && note[e - 1] <= ' ') e--
            if (e > s) return note.substring(s, e)
            i = nl + 1
        }
        return ""
    }

    private fun TaskListRow.toListItem(): TaskListItem {
        val (done, total) = countSteps(stepsRaw)
        return TaskListItem(
            id = id,
            title = title,
            due = due,
            remindAt = remindAt,
            starred = starred,
            completed = completed,
            hasRepeat = hasRepeat,
            stepsDone = done,
            stepsTotal = total,
            tags = Tags.parseRaw(tagsRaw),
            listId = listId,
            notePreview = firstNoteLine(note),
            attachmentsCount = TaskEntity.countAttachments(attachmentsRaw)
        )
    }

    private fun countSteps(raw: String): Pair<Int, Int> {
        if (raw.isEmpty()) return 0 to 0
        var done = 0
        var total = 0
        var i = 0
        val len = raw.length
        while (i < len) {
            var nextNewline = raw.indexOf('\n', i)
            if (nextNewline == -1) nextNewline = len
            var start = i
            while (start < nextNewline && raw[start] <= ' ') start++
            var end = nextNewline
            while (end > start && raw[end - 1] <= ' ') end--
            if (end > start) {
                total++
                if (end - start >= 4 && raw[start] == '[' && raw[start + 1] == 'x' && raw[start + 2] == ']' && raw[start + 3] == ' ') {
                    done++
                }
            }
            i = nextNewline + 1
        }
        return done to total
    }

    private fun findMatchingStep(raw: String, query: String): String? {
        if (raw.isEmpty()) return null
        var i = 0
        val len = raw.length
        while (i < len) {
            var nextNewline = raw.indexOf('\n', i)
            if (nextNewline == -1) nextNewline = len
            val line = raw.substring(i, nextNewline).trim()
            val text = when {
                line.startsWith("[x] ") || line.startsWith("[ ] ") -> line.substring(4)
                else -> line
            }
            if (text.isNotEmpty() && text.contains(query, ignoreCase = true)) {
                return text
            }
            i = nextNewline + 1
        }
        return null
    }

    private fun extractSnippet(text: String, query: String): String {
        val idx = text.indexOf(query, ignoreCase = true)
        if (idx == -1) return ""
        val start = (idx - 16).coerceAtLeast(0)
        val end = (idx + query.length + 24).coerceAtMost(text.length)
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < text.length) "…" else ""
        return prefix + text.substring(start, end).replace('\n', ' ') + suffix
    }

    fun search(query: String, folder: Folder = Folder.PLANNED): List<Task> {
        val q = query.trim()
        if (q.isEmpty()) {
            return if (folder == Folder.PLANNED) plannedSorted() else all(folder)
        }
        val tasks = all(folder)
        val filtered = tasks.filter { t ->
            t.title.contains(q, ignoreCase = true) ||
                t.note.contains(q, ignoreCase = true) ||
                t.steps.any { it.text.contains(q, ignoreCase = true) }
        }
        return if (folder == Folder.DONE) {
            filtered.sortedWith(
                compareBy<Task>(
                    { !it.title.startsWith(q, ignoreCase = true) },
                    { !it.title.contains(q, ignoreCase = true) }
                ).thenByDescending { it.completed ?: LocalDateTime.MIN }
                 .thenByDescending { it.due ?: LocalDate.MIN }
            )
        } else {
            filtered.sortedWith(
                compareBy<Task>(
                    { !it.title.startsWith(q, ignoreCase = true) },
                    { !it.title.contains(q, ignoreCase = true) },
                    { it.due ?: LocalDate.MAX },
                    { !it.starred },
                    { it.created }
                )
            )
        }
    }

    suspend fun findSuspend(id: String): Pair<Task, Folder>? = withContext(Dispatchers.IO) {
        ensureReady()
        awaitPendingWrites()
        val entity = dao.getById(id)
        if (entity != null) return@withContext entity.toTask() to entity.folder
        for (f in Folder.values()) {
            val x = file(f, id)
            if (x.exists()) {
                val t = runCatching { Md.parse(id, x.readText()) }.getOrNull() ?: continue
                dao.insertOrUpdate(TaskEntity.fromTask(t, f))
                return@withContext t to f
            }
        }
        null
    }

    fun find(id: String): Pair<Task, Folder>? =
        runBlocking(Dispatchers.IO) {
            findSuspend(id)
        }

    private fun writeMdFile(t: Task, f: Folder) {
        val d = dir(f)
        if (!d.exists()) d.mkdirs()
        val target = File(d, "${t.id}.md")
        val tmp = File(d, "${t.id}.tmp")
        val content = Md.write(t)
        tmp.writeText(content)
        if (!tmp.renameTo(target)) {
            target.writeText(content)
            tmp.delete()
        }
    }

    private fun moveMdFile(from: File, to: File) {
        to.parentFile?.let { if (!it.exists()) it.mkdirs() }
        if (!from.renameTo(to)) {
            from.copyTo(to, overwrite = true)
            from.delete()
        }
    }

    private fun deleteMdFile(f: Folder, id: String) {
        file(f, id).delete()
    }

    private fun changed() {
        TodoWidget.refresh(app)
        synchronized(glanceLock) {
            glanceRefreshJob?.cancel()
            glanceRefreshJob = ioScope.launch {
                delay(GLANCE_DEBOUNCE_MS)
                runCatching {
                    com.todomd.glance.TodoGlanceWidget.refreshAll(app)
                }
            }
        }
    }

    suspend fun saveSuspend(t: Task, f: Folder) = withContext(Dispatchers.IO) {
        ensureReady()
        dao.insertOrUpdate(TaskEntity.fromTask(t, f))
        writeMdFile(t, f)
        if (f == Folder.PLANNED && t.remindAt != null) {
            ReminderScheduler.schedule(app, t)
        } else {
            ReminderScheduler.cancel(app, t.id)
        }
        changed()
    }

    fun saveAsync(t: Task, f: Folder, requireExisting: Boolean = false): Job {
        val snap = snapshotTask(t)
        return enqueueWrite {
            if (requireExisting && !dao.existsInFolder(snap.id, f)) return@enqueueWrite
            dao.insertOrUpdate(TaskEntity.fromTask(snap, f))
            writeMdFile(snap, f)
            if (f == Folder.PLANNED && snap.remindAt != null) {
                ReminderScheduler.schedule(app, snap)
            } else {
                ReminderScheduler.cancel(app, snap.id)
            }
            changed()
        }
    }

    suspend fun saveBatchSuspend(items: List<Pair<Task, Folder>>) = withContext(Dispatchers.IO) {
        ensureReady()
        if (items.isEmpty()) return@withContext
        val entities = items.map { (task, folder) -> TaskEntity.fromTask(task, folder) }
        dao.insertAll(entities)
        for ((task, folder) in items) {
            writeMdFile(task, folder)
            if (folder == Folder.PLANNED && task.remindAt != null) {
                ReminderScheduler.schedule(app, task)
            } else {
                ReminderScheduler.cancel(app, task.id)
            }
        }
        changed()
    }

    fun save(t: Task, f: Folder) {
        runBlocking(Dispatchers.IO) {
            saveSuspend(t, f)
        }
    }

    fun completeAsync(id: String): Job = enqueueWrite {
        completeInternal(id)
    }

    fun restoreAsync(id: String): Job = enqueueWrite {
        restoreInternal(id)
    }

    fun trashAsync(id: String): Job = enqueueWrite {
        trashInternal(id)
    }

    private fun snapshotTask(t: Task): Task = Task(
        id = t.id,
        title = t.title,
        due = t.due,
        remindAt = t.remindAt,
        starred = t.starred,
        repeat = t.repeat?.copy(),
        created = t.created,
        completed = t.completed,
        from = t.from,
        steps = t.steps.map { Step(it.text, it.done) }.toMutableList(),
        note = t.note,
        listId = t.listId,
        attachments = t.attachments.map { it.copy() }.toMutableList()
    )

    fun create(
        title: String,
        due: LocalDate? = null,
        starred: Boolean = false,
        listId: String? = null,
        remindAt: LocalDateTime? = null,
        repeat: Repeat? = null,
        note: String = "",
        attachments: List<TaskAttachment> = emptyList()
    ): Task {
        val t = Task(
            id = newId(),
            title = title.trim(),
            due = due,
            remindAt = remindAt,
            starred = starred,
            repeat = repeat,
            note = note.trim(),
            listId = listId,
            attachments = attachments.toMutableList()
        )
        save(t, Folder.PLANNED)
        return t
    }

    fun importAttachment(uri: Uri): TaskAttachment? {
        return runCatching {
            val cr = app.contentResolver
            var displayName = "Файл"
            var reportedSize = 0L
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) {
                        c.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                    }
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) {
                        reportedSize = c.getLong(sizeIdx).coerceAtLeast(0L)
                    }
                }
            }
            if (uri.scheme == "file") uri.lastPathSegment?.takeIf { it.isNotBlank() }?.let { displayName = it }
            val mime = cr.getType(uri) ?: android.webkit.MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(displayName.substringAfterLast('.', "").lowercase()).orEmpty()
            if (!attachmentsDir.exists()) attachmentsDir.mkdirs()
            val safeExt = displayName.substringAfterLast('.', "").replace(Regex("[^a-zA-Z0-9]"), "").take(8)
            val fileName = "att_${System.currentTimeMillis()}_${(1000..9999).random()}" +
                if (safeExt.isNotEmpty()) ".$safeExt" else ""
            val dest = File(attachmentsDir, fileName)
            val maxBytes = 25L * 1024L * 1024L
            var copied = 0L
            cr.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        copied += r
                        if (copied > maxBytes) {
                            dest.delete()
                            return null
                        }
                        out.write(buf, 0, r)
                    }
                }
            } ?: return null
            TaskAttachment(
                uri = dest.absolutePath,
                name = displayName.take(120),
                mime = mime,
                sizeBytes = if (copied > 0L) copied else reportedSize
            )
        }.getOrNull()
    }

    fun resolveAttachmentFile(path: String): File? {
        if (path.isBlank()) return null
        return runCatching {
            val base = attachmentsDir.canonicalFile
            val candidate = File(path).canonicalFile
            val basePrefix = base.path + File.separator
            if (candidate.path.startsWith(basePrefix) && candidate.exists() && candidate.isFile) {
                candidate
            } else null
        }.getOrNull()
    }

    fun deleteAttachmentFile(path: String) {
        resolveAttachmentFile(path)?.delete()
    }

    /** Новый файл в папке вложений (голосовые сообщения, фото с камеры). */
    fun newAttachmentFile(prefix: String, ext: String): File {
        if (!attachmentsDir.exists()) attachmentsDir.mkdirs()
        return File(attachmentsDir, "${prefix}_${System.currentTimeMillis()}_${(1000..9999).random()}.$ext")
    }

    /** Файлы в папке приложения (новые сверху) — для «SavedDo · Поиск в папке приложения». */
    fun appFiles(): List<File> =
        attachmentsDir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()

    /** Папка с JSON-лентами «Поток задачи». */
    fun streamsDir(): File = File(root, "streams").apply { if (!exists()) mkdirs() }

    fun toggleStar(id: String) {
        runBlocking(Dispatchers.IO) {
            ensureReady()
            val (t, f) = findSuspend(id) ?: return@runBlocking
            t.starred = !t.starred
            saveSuspend(t, f)
        }
    }

    suspend fun updateSortOrder(orderedIds: List<String>) = withContext(Dispatchers.IO) {
        ensureReady()
        dao.updateSortOrders(orderedIds)
        changed()
    }

    fun postponeToTomorrow(id: String): Task? = postponeTo(id, LocalDate.now().plusDays(1))

    /** Переносит запланированную задачу на дату [date], сохраняя время напоминания. */
    fun postponeTo(id: String, date: LocalDate): Task? {
        return runBlocking(Dispatchers.IO) {
            ensureReady()
            val (t, f) = findSuspend(id) ?: return@runBlocking null
            if (f != Folder.PLANNED) return@runBlocking null
            t.due = date
            t.remindAt = t.remindAt?.let { LocalDateTime.of(date, it.toLocalTime()) }
            saveSuspend(t, Folder.PLANNED)
            t
        }
    }

    private suspend fun completeInternal(id: String): Task? {
        ensureReady()
        val (t, f) = findSuspend(id) ?: return null
        if (f != Folder.PLANNED) return null
        t.completed = LocalDateTime.now()
        val next = t.next(LocalDate.now())
        dao.insertOrUpdate(TaskEntity.fromTask(t, Folder.DONE))
        if (next != null) {
            dao.insertOrUpdate(TaskEntity.fromTask(next, Folder.PLANNED))
        }
        writeMdFile(t, Folder.DONE)
        deleteMdFile(Folder.PLANNED, id)
        ReminderScheduler.cancel(app, id)
        if (next != null) {
            writeMdFile(next, Folder.PLANNED)
            if (next.remindAt != null) ReminderScheduler.schedule(app, next)
        }
        changed()
        return t
    }

    fun complete(id: String): Task? =
        runBlocking(Dispatchers.IO) {
            completeInternal(id)
        }

    private suspend fun restoreInternal(id: String): Task? {
        ensureReady()
        val (t, f) = findSuspend(id) ?: return null
        if (f != Folder.DONE) return null
        t.completed = null
        val generatedIds = dao.getGeneratedRepeatIds(id)
        dao.insertOrUpdate(TaskEntity.fromTask(t, Folder.PLANNED))
        if (generatedIds.isNotEmpty()) {
            dao.deleteGeneratedRepeat(id)
        }
        writeMdFile(t, Folder.PLANNED)
        deleteMdFile(Folder.DONE, id)
        for (genId in generatedIds) {
            deleteMdFile(Folder.PLANNED, genId)
            ReminderScheduler.cancel(app, genId)
        }
        if (t.remindAt != null) ReminderScheduler.schedule(app, t)
        changed()
        return t
    }

    fun restore(id: String): Task? =
        runBlocking(Dispatchers.IO) {
            restoreInternal(id)
        }

    private suspend fun trashInternal(id: String) {
        ensureReady()
        val (t, _) = findSuspend(id) ?: return
        dao.insertOrUpdate(TaskEntity.fromTask(t, Folder.TRASH))
        for (folder in listOf(Folder.PLANNED, Folder.DONE)) {
            val s = file(folder, id)
            if (s.exists()) moveMdFile(s, file(Folder.TRASH, id))
        }
        ReminderScheduler.cancel(app, id)
        changed()
    }

    fun trash(id: String) {
        runBlocking(Dispatchers.IO) {
            trashInternal(id)
        }
    }

    fun trashAllDone() {
        runBlocking(Dispatchers.IO) {
            ensureReady()
            dao.trashAllDone()
            dir(Folder.DONE).listFiles { x -> x.isFile && x.name.endsWith(".md") }?.forEach {
                moveMdFile(it, File(dir(Folder.TRASH), it.name))
            }
            changed()
        }
    }

    fun untrash(id: String) {
        runBlocking(Dispatchers.IO) {
            ensureReady()
            val (t, f) = findSuspend(id) ?: return@runBlocking
            if (f != Folder.TRASH) return@runBlocking
            val targetFolder = if (t.completed != null) Folder.DONE else Folder.PLANNED
            dao.insertOrUpdate(TaskEntity.fromTask(t, targetFolder))
            val s = file(Folder.TRASH, id)
            if (s.exists()) moveMdFile(s, file(targetFolder, id))
            if (targetFolder == Folder.PLANNED && t.remindAt != null) {
                ReminderScheduler.schedule(app, t)
            }
            changed()
        }
    }

    fun deleteForever(id: String) {
        runBlocking(Dispatchers.IO) {
            ensureReady()
            dao.deleteById(id)
            deleteMdFile(Folder.TRASH, id)
            ReminderScheduler.cancel(app, id)
        }
    }

    fun emptyTrash() {
        runBlocking(Dispatchers.IO) {
            ensureReady()
            dao.deleteByFolder(Folder.TRASH)
            dir(Folder.TRASH).listFiles()?.forEach { it.delete() }
        }
    }
}
