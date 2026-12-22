package com.todomd.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.todomd.Folder
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.LocalDateTime

data class TaskListRow(
    val id: String,
    val title: String,
    val due: LocalDate?,
    val remindAt: LocalDateTime?,
    val starred: Boolean,
    val completed: LocalDateTime?,
    val hasRepeat: Boolean,
    val stepsRaw: String,
    val tagsRaw: String,
    val listId: String?,
    val note: String = "",
    val attachmentsRaw: String = ""
)

data class TaskSearchRow(
    val id: String,
    val title: String,
    val due: LocalDate?,
    val remindAt: LocalDateTime?,
    val starred: Boolean,
    val completed: LocalDateTime?,
    val hasRepeat: Boolean,
    val stepsRaw: String,
    val note: String,
    val tagsRaw: String,
    val listId: String?,
    val attachmentsRaw: String = ""
)

data class TabCounts(
    val planned: Int,
    val starred: Int,
    val done: Int
)

/** Строка для карточки корзины: updatedAt — момент перемещения в корзину. */
data class TrashRow(
    val id: String,
    val title: String,
    val listId: String?,
    val note: String,
    val stepsRaw: String,
    val updatedAt: Long
)

data class HomeCounts(
    val planned: Int,
    val scheduled: Int,
    val inbox: Int,
    val starred: Int,
    val done: Int
)

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks WHERE folder = :folder")
    fun observeByFolder(folder: Folder): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE folder = :folder")
    suspend fun getByFolder(folder: Folder): List<TaskEntity>

    @Query(
        "SELECT id, title, due, remindAt, starred, completed, (repeatUnit IS NOT NULL) AS hasRepeat, stepsRaw, tagsRaw, listId, note, attachmentsRaw " +
            "FROM tasks WHERE folder = 'PLANNED' " +
            "ORDER BY (sortOrder = 0) ASC, sortOrder ASC, (due IS NULL) ASC, due ASC, starred DESC, created ASC"
    )
    suspend fun getPlannedList(): List<TaskListRow>

    @Query(
        "SELECT id, title, due, remindAt, starred, completed, (repeatUnit IS NOT NULL) AS hasRepeat, stepsRaw, tagsRaw, listId, note, attachmentsRaw " +
            "FROM tasks WHERE folder = 'PLANNED' AND due IS NOT NULL " +
            "ORDER BY due ASC, starred DESC, created ASC"
    )
    suspend fun getScheduledList(): List<TaskListRow>

    @Query(
        "SELECT id, title, due, remindAt, starred, completed, (repeatUnit IS NOT NULL) AS hasRepeat, stepsRaw, tagsRaw, listId, note, attachmentsRaw " +
            "FROM tasks WHERE folder = 'PLANNED' AND due IS NULL AND (listId IS NULL OR listId = '') " +
            "ORDER BY (sortOrder = 0) ASC, sortOrder ASC, (due IS NULL) ASC, due ASC, starred DESC, created ASC"
    )
    suspend fun getInboxList(): List<TaskListRow>

    @Query(
        "SELECT id, title, due, remindAt, starred, completed, (repeatUnit IS NOT NULL) AS hasRepeat, stepsRaw, tagsRaw, listId, note, attachmentsRaw " +
            "FROM tasks WHERE folder = 'PLANNED' AND starred = 1 " +
            "ORDER BY (due IS NULL) ASC, due ASC, created ASC"
    )
    suspend fun getStarredList(): List<TaskListRow>

    @Query(
        "SELECT id, title, due, remindAt, starred, completed, (repeatUnit IS NOT NULL) AS hasRepeat, stepsRaw, tagsRaw, listId, note, attachmentsRaw " +
            "FROM tasks WHERE folder = 'PLANNED' AND listId = :listId " +
            "ORDER BY (sortOrder = 0) ASC, sortOrder ASC, (due IS NULL) ASC, due ASC, starred DESC, created ASC"
    )
    suspend fun getByListId(listId: String): List<TaskListRow>

    @Query(
        "SELECT id, title, due, remindAt, starred, completed, (repeatUnit IS NOT NULL) AS hasRepeat, stepsRaw, tagsRaw, listId, note, attachmentsRaw " +
            "FROM tasks WHERE folder = 'PLANNED' " +
            "ORDER BY (sortOrder = 0) ASC, sortOrder ASC, (due IS NULL) ASC, due ASC, starred DESC, created ASC " +
            "LIMIT :limit"
    )
    suspend fun getPlannedListLimited(limit: Int): List<TaskListRow>

    @Query(
        "SELECT id, title, due, remindAt, starred, completed, (repeatUnit IS NOT NULL) AS hasRepeat, stepsRaw, tagsRaw, listId, note, attachmentsRaw " +
            "FROM tasks WHERE folder = 'DONE' AND completed LIKE :todayPrefix || '%' " +
            "ORDER BY completed DESC"
    )
    suspend fun getDoneTodayList(todayPrefix: String): List<TaskListRow>

    @Query(
        "SELECT id, title, due, remindAt, starred, completed, (repeatUnit IS NOT NULL) AS hasRepeat, stepsRaw, tagsRaw, listId, note, attachmentsRaw " +
            "FROM tasks WHERE folder = 'DONE' " +
            "ORDER BY (due IS NULL) ASC, due DESC, (completed IS NULL) ASC, completed DESC " +
            "LIMIT :limit OFFSET :offset"
    )
    suspend fun getDoneListByDue(limit: Int, offset: Int): List<TaskListRow>

    @Query(
        "SELECT id, title, due, remindAt, starred, completed, (repeatUnit IS NOT NULL) AS hasRepeat, stepsRaw, tagsRaw, listId, note, attachmentsRaw " +
            "FROM tasks WHERE folder = 'DONE' " +
            "ORDER BY (completed IS NULL) ASC, completed DESC " +
            "LIMIT :limit OFFSET :offset"
    )
    suspend fun getDoneListByCompleted(limit: Int, offset: Int): List<TaskListRow>

    @Query(
        "SELECT id, title, due, remindAt, starred, completed, (repeatUnit IS NOT NULL) AS hasRepeat, stepsRaw, tagsRaw, listId, note, attachmentsRaw " +
            "FROM tasks WHERE folder = 'DONE' " +
            "ORDER BY title COLLATE LOCALIZED ASC " +
            "LIMIT :limit OFFSET :offset"
    )
    suspend fun getDoneListByTitle(limit: Int, offset: Int): List<TaskListRow>

    @Query(
        "SELECT id, title, due, remindAt, starred, completed, (repeatUnit IS NOT NULL) AS hasRepeat, stepsRaw, tagsRaw, listId, note, attachmentsRaw " +
            "FROM tasks WHERE folder = 'TRASH' " +
            "ORDER BY title COLLATE LOCALIZED ASC " +
            "LIMIT :limit OFFSET :offset"
    )
    suspend fun getTrashList(limit: Int, offset: Int): List<TaskListRow>

    @Query(
        "SELECT id, title, listId, note, stepsRaw, updatedAt FROM tasks WHERE folder = 'TRASH' " +
            "ORDER BY updatedAt ASC"
    )
    suspend fun getTrashRows(): List<TrashRow>

    @Query(
        "SELECT id, title, due, remindAt, starred, completed, (repeatUnit IS NOT NULL) AS hasRepeat, stepsRaw, note, tagsRaw, listId, attachmentsRaw " +
            "FROM tasks WHERE folder = :folder"
    )
    suspend fun getSearchRows(folder: Folder): List<TaskSearchRow>

    @Query("SELECT tagsRaw FROM tasks WHERE folder != 'TRASH' AND tagsRaw != ''")
    suspend fun getAllTagsRaw(): List<String>

    @Query("SELECT * FROM tasks WHERE folder = 'PLANNED' AND remindAt IS NOT NULL")
    suspend fun getPlannedWithReminder(): List<TaskEntity>

    @Query("UPDATE tasks SET folder = 'TRASH', updatedAt = :now WHERE folder = 'DONE'")
    suspend fun trashAllDone(now: Long = System.currentTimeMillis())

    @Query("UPDATE tasks SET listId = NULL, updatedAt = :now WHERE listId = :listId")
    suspend fun clearListId(listId: String, now: Long = System.currentTimeMillis())

    @Query("SELECT * FROM tasks WHERE listId = :listId")
    suspend fun getEntitiesByListId(listId: String): List<TaskEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM tasks WHERE id = :id AND folder = :folder)")
    suspend fun existsInFolder(id: String, folder: Folder): Boolean

    @Query("SELECT * FROM tasks WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TaskEntity?

    @Query(
        "SELECT " +
            "COALESCE(SUM(CASE WHEN folder = 'PLANNED' THEN 1 ELSE 0 END), 0) AS planned, " +
            "COALESCE(SUM(CASE WHEN folder = 'PLANNED' AND starred = 1 THEN 1 ELSE 0 END), 0) AS starred, " +
            "COALESCE(SUM(CASE WHEN folder = 'DONE' THEN 1 ELSE 0 END), 0) AS done " +
            "FROM tasks"
    )
    suspend fun getTabCounts(): TabCounts

    @Query(
        "SELECT " +
            "COALESCE(SUM(CASE WHEN folder = 'PLANNED' THEN 1 ELSE 0 END), 0) AS planned, " +
            "COALESCE(SUM(CASE WHEN folder = 'PLANNED' AND due IS NOT NULL THEN 1 ELSE 0 END), 0) AS scheduled, " +
            "COALESCE(SUM(CASE WHEN folder = 'PLANNED' AND due IS NULL AND (listId IS NULL OR listId = '') THEN 1 ELSE 0 END), 0) AS inbox, " +
            "COALESCE(SUM(CASE WHEN folder = 'PLANNED' AND starred = 1 THEN 1 ELSE 0 END), 0) AS starred, " +
            "COALESCE(SUM(CASE WHEN folder = 'DONE' THEN 1 ELSE 0 END), 0) AS done " +
            "FROM tasks"
    )
    suspend fun getHomeCounts(): HomeCounts

    @Query("SELECT * FROM tasks")
    suspend fun getAll(): List<TaskEntity>

    @Query("SELECT COUNT(*) FROM tasks")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(task: TaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tasks: List<TaskEntity>)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM tasks WHERE folder = :folder")
    suspend fun deleteByFolder(folder: Folder)

    @Query("SELECT id FROM tasks WHERE folder = 'TRASH' AND updatedAt < :cutoff")
    suspend fun getExpiredTrashIds(cutoff: Long): List<String>

    @Query("DELETE FROM tasks WHERE folder = 'TRASH' AND updatedAt < :cutoff")
    suspend fun deleteExpiredTrash(cutoff: Long): Int

    @Query("SELECT id FROM tasks WHERE folder = 'PLANNED' AND fromId = :fromId")
    suspend fun getGeneratedRepeatIds(fromId: String): List<String>

    @Query("DELETE FROM tasks WHERE folder = 'PLANNED' AND fromId = :fromId")
    suspend fun deleteGeneratedRepeat(fromId: String)

    @Query("UPDATE tasks SET starred = NOT starred, updatedAt = :now WHERE id = :id")
    suspend fun toggleStar(id: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE tasks SET sortOrder = :sortOrder, updatedAt = :now WHERE id = :id")
    suspend fun updateSortOrder(id: String, sortOrder: Int, now: Long = System.currentTimeMillis())

    @Transaction
    suspend fun updateSortOrders(orderedIds: List<String>, now: Long = System.currentTimeMillis()) {
        orderedIds.forEachIndexed { index, id ->
            updateSortOrder(id, index + 1, now)
        }
    }

    @Query("SELECT * FROM tasks WHERE folder = :folder AND (title LIKE '%' || :query || '%' OR note LIKE '%' || :query || '%' OR stepsRaw LIKE '%' || :query || '%')")
    suspend fun searchByFolder(folder: Folder, query: String): List<TaskEntity>

    @Query("UPDATE tasks SET folder = :newFolder, completed = :completed, updatedAt = :now WHERE id = :id")
    suspend fun updateFolder(
        id: String,
        newFolder: Folder,
        completed: java.time.LocalDateTime?,
        now: Long = System.currentTimeMillis()
    )
}
