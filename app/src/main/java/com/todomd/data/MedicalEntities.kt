package com.todomd.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.todomd.RUnit
import com.todomd.Repeat
import java.time.LocalDate

/** Личные медданные: единственная строка (id = 1). */
@Entity(tableName = "medical_card")
data class MedicalCardEntity(
    @PrimaryKey val id: Int = 1,
    val policy: String = "",
    val blood: String = "",
    val height: String = "",
    val weight: String = "",
    /** Аллергии через запятую или с новой строки. */
    val allergies: String = ""
) {
    val allergyList: List<String> get() = allergies.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }
}

/**
 * Запись медкарты. [kind] — специализация (приём врача), тип анализа или тип диагностики.
 * Сообщения потока лежат в [com.todomd.TaskStreamStore] под ключом [id].
 */
@Entity(tableName = "medical_entries")
data class MedicalEntryEntity(
    @PrimaryKey val id: String,
    val type: String,
    val dateIso: String,
    val timeHm: String = "",
    val repeatUnit: String? = null,
    val repeatInterval: Int = 1,
    val repeatDays: String = "",
    val repeatUntil: String? = null,
    val repeatCount: Int? = null,
    val kind: String = "",
    val doctor: String = "",
    val place: String = "",
    val title: String = "",
    val subtitle: String = "",
    val status: String = "active",
    val created: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val date: LocalDate get() = runCatching { LocalDate.parse(dateIso) }.getOrDefault(LocalDate.now())

    val repeat: Repeat?
        get() = repeatUnit?.let { u ->
            runCatching {
                Repeat(
                    unit = RUnit.valueOf(u),
                    interval = repeatInterval,
                    days = repeatDays.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet(),
                    until = repeatUntil?.let { LocalDate.parse(it) },
                    count = repeatCount
                )
            }.getOrNull()
        }

    fun withRepeat(r: Repeat?): MedicalEntryEntity = copy(
        repeatUnit = r?.unit?.name,
        repeatInterval = r?.interval ?: 1,
        repeatDays = r?.days?.joinToString(",") ?: "",
        repeatUntil = r?.until?.toString(),
        repeatCount = r?.count
    )
}

@Dao
interface MedicalDao {
    @Query("SELECT * FROM medical_card WHERE id = 1")
    suspend fun card(): MedicalCardEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveCard(card: MedicalCardEntity)

    @Query("SELECT * FROM medical_entries ORDER BY dateIso DESC, timeHm DESC, created DESC")
    suspend fun entries(): List<MedicalEntryEntity>

    @Query("SELECT * FROM medical_entries WHERE id = :id")
    suspend fun entry(id: String): MedicalEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveEntry(entry: MedicalEntryEntity)

    @Query("DELETE FROM medical_entries WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT COUNT(*) FROM medical_entries")
    suspend fun count(): Int

    /** История значений для автоподстановки: свежие сверху, без повторов. */
    @Query("SELECT kind FROM medical_entries WHERE type = :type AND kind != '' GROUP BY kind ORDER BY MAX(updatedAt) DESC LIMIT 30")
    suspend fun kinds(type: String): List<String>

    @Query("SELECT doctor FROM medical_entries WHERE type = :type AND doctor != '' GROUP BY doctor ORDER BY MAX(updatedAt) DESC LIMIT 30")
    suspend fun doctors(type: String): List<String>

    @Query("SELECT place FROM medical_entries WHERE type = :type AND place != '' GROUP BY place ORDER BY MAX(updatedAt) DESC LIMIT 30")
    suspend fun places(type: String): List<String>

    @Query("SELECT * FROM medical_entries WHERE type = :type AND doctor = :doctor ORDER BY updatedAt DESC LIMIT 1")
    suspend fun lastByDoctor(type: String, doctor: String): MedicalEntryEntity?
}
