package com.todomd.data

import androidx.room.TypeConverter
import com.todomd.Folder
import com.todomd.RUnit
import java.time.LocalDate
import java.time.LocalDateTime

class Converters {
    @TypeConverter
    fun fromLocalDate(date: LocalDate?): String? = date?.toString()

    @TypeConverter
    fun toLocalDate(str: String?): LocalDate? = str?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    @TypeConverter
    fun fromLocalDateTime(dt: LocalDateTime?): String? = dt?.toString()

    @TypeConverter
    fun toLocalDateTime(str: String?): LocalDateTime? = str?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }

    @TypeConverter
    fun fromFolder(f: Folder): String = f.name

    @TypeConverter
    fun toFolder(name: String): Folder = runCatching { Folder.valueOf(name) }.getOrDefault(Folder.PLANNED)

    @TypeConverter
    fun fromRUnit(u: RUnit?): String? = u?.name

    @TypeConverter
    fun toRUnit(name: String?): RUnit? = name?.let { runCatching { RUnit.valueOf(it) }.getOrNull() }

    @TypeConverter
    fun fromIntSet(set: Set<Int>?): String? = set?.joinToString(",")

    @TypeConverter
    fun toIntSet(str: String?): Set<Int> =
        str?.split(',')
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?.filter { it in 1..7 }
            ?.toSet()
            ?: emptySet()
}
