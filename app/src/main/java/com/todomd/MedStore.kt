package com.todomd

import android.content.Context
import com.todomd.data.AppDatabase
import com.todomd.data.MedicalCardEntity
import com.todomd.data.MedicalEntryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Тип услуги медкарты: ключ в БД, подписи, цвет и иконка карточки, набор полей формы. */
enum class MedType(
    val key: String,
    val menuTitle: String,
    val chipTitle: String,
    val formTitle: String,
    val color: Int,
    val iconRes: Int,
    val kindLabel: String,
    val kindHint: String,
    val hasDoctor: Boolean,
    val placeHint: String
) {
    DOCTOR(
        "doctor_visit", "Прием врача", "Приём врача", "Прием врача", Pal.GREEN, R.drawable.ic_med_doctor,
        "Специализация", "Например: терапевт", true, "Где был прием врача"
    ),
    ANALYSIS(
        "analysis", "Анализ", "Анализы", "Анализ", Pal.PURPLE, R.drawable.ic_med_test,
        "Тип анализа", "Например: биохимический анализ крови", false, "Где сдавали анализы"
    ),
    DIAGNOSTICS(
        "diagnostics", "Диагностика", "Диагностика", "Диагностика", Pal.ORANGE, R.drawable.ic_med_ecg,
        "Тип диагностики", "Например: ЭКГ", true, "Где проходили диагностику"
    );

    companion object {
        fun of(key: String?): MedType = values().firstOrNull { it.key == key } ?: DOCTOR
    }
}

/** Доступ к данным медкарты (Room) и история значений для автоподстановки. */
object MedStore {
    private fun dao(ctx: Context) = AppDatabase.get(ctx).medicalDao()

    suspend fun card(ctx: Context): MedicalCardEntity = withContext(Dispatchers.IO) { dao(ctx).card() ?: MedicalCardEntity() }
    suspend fun saveCard(ctx: Context, c: MedicalCardEntity) = withContext(Dispatchers.IO) { dao(ctx).saveCard(c) }
    suspend fun entries(ctx: Context): List<MedicalEntryEntity> = withContext(Dispatchers.IO) { dao(ctx).entries() }
    suspend fun entry(ctx: Context, id: String): MedicalEntryEntity? = withContext(Dispatchers.IO) { dao(ctx).entry(id) }
    suspend fun count(ctx: Context): Int = withContext(Dispatchers.IO) { dao(ctx).count() }

    /** Сохранить запись: заголовок и подзаголовок карточки собираются из полей формы. */
    suspend fun save(ctx: Context, e: MedicalEntryEntity) = withContext(Dispatchers.IO) {
        val type = MedType.of(e.type)
        dao(ctx).saveEntry(
            e.copy(
                title = e.kind.ifBlank { type.chipTitle },
                subtitle = listOf(e.place, e.doctor).filter { it.isNotBlank() }.joinToString(" · "),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun delete(ctx: Context, id: String) = withContext(Dispatchers.IO) {
        dao(ctx).delete(id)
        withContext(TaskStreamStore.io) { TaskStreamStore.delete(ctx, id) }
    }

    suspend fun kinds(ctx: Context, t: MedType) = withContext(Dispatchers.IO) { dao(ctx).kinds(t.key) }
    suspend fun doctors(ctx: Context, t: MedType) = withContext(Dispatchers.IO) { dao(ctx).doctors(t.key) }
    suspend fun places(ctx: Context, t: MedType) = withContext(Dispatchers.IO) { dao(ctx).places(t.key) }
    suspend fun lastByDoctor(ctx: Context, t: MedType, doctor: String) =
        withContext(Dispatchers.IO) { dao(ctx).lastByDoctor(t.key, doctor) }
}
