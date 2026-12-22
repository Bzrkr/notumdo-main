package com.todomd

import android.content.Context
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject

data class CustomList(
    val id: String,
    val name: String,
    val icon: String,
    val badgeColorHex: String,
    val iconBgHex: String,
    val folder: String
) {
    private val cachedBadgeColor: Int = runCatching { Color.parseColor(badgeColorHex) }.getOrDefault(Pal.BLUE)
    private val cachedIconBgColor: Int = runCatching { Color.parseColor(iconBgHex) }.getOrDefault(Pal.CARD)

    fun badgeColor(): Int = cachedBadgeColor
    fun iconBgColor(): Int = cachedIconBgColor
}

/**
 * Хранилище папок («Работа», «Дом», «Хобби» и др.) и пользовательских списков («МОИ СПИСКИ»).
 */
class ListStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val PREFS_NAME = "saveddo_lists_v1"
        private const val KEY_FOLDERS = "folders_json"
        private const val KEY_LISTS = "lists_json"
        private const val KEY_HOME_SLOTS = "home_slots_json"
        private const val KEY_PALETTE = "bg_palette_json"
        private const val KEY_FOLDER_PALETTE = "folder_palette_json"
        private const val KEY_FOLDER_COLORS = "folder_colors_json"
        /** Дополнительные папки списков: список может быть сразу в нескольких папках. */
        private const val KEY_FOLDER_MEMBERS = "folder_members_json"
        /** Папка «Без папки»: список виден только во вкладке «Все». */
        const val NO_FOLDER = ""

        fun hex(color: Int): String = String.format("#%06X", 0xFFFFFF and color)

        /** Тёмная подложка иконки списка из основного цвета (≈30% цвета поверх фона). */
        fun iconBgFor(color: Int): Int {
            val a = 0.3f
            fun ch(c: Int, b: Int) = (c * a + b * (1 - a)).toInt()
            return Color.rgb(
                ch(Color.red(color), Color.red(Pal.BG)),
                ch(Color.green(color), Color.green(Pal.BG)),
                ch(Color.blue(color), Color.blue(Pal.BG))
            )
        }
        /** Максимум карточек в верхнем блоке главного экрана. */
        const val MAX_HOME_SLOTS = 8
        const val FOLDER_ALL = "Все"

        @Volatile
        private var instance: ListStore? = null

        fun get(context: Context): ListStore =
            instance ?: synchronized(this) {
                instance ?: ListStore(context.applicationContext).also { instance = it }
            }

        private val cacheLock = Any()
        @Volatile
        private var cachedFolders: List<String>? = null
        @Volatile
        private var cachedLists: List<CustomList>? = null
        @Volatile
        private var cachedListsById: Map<String, CustomList>? = null

        val COLOR_PRESETS: List<Pair<String, String>> = listOf(
            "#7A6232" to "#463D25", // warm amber/gold
            "#1FA85B" to "#223E36", // emerald green
            "#B5A61C" to "#414325", // olive yellow
            "#75788A" to "#353644", // cool slate
            "#C026D3" to "#442648", // orchid purple
            "#4B6BFF" to "#243054", // royal blue
            "#F58216" to "#4A321F", // tangerine orange
            "#F43F63" to "#4B2430"  // rose pink
        )

        val ICON_PRESETS: List<String> = listOf(
            "💡", "🚀", "💊", "🥐", "🏋️", "📚", "🎯", "🛒", "✈️", "🎵", "💼", "🏡"
        )

        private fun defaultFolders(): List<String> = listOf("Работа", "Дом", "Хобби")

        private fun defaultLists(): List<CustomList> = listOf(
            CustomList("ideas", "Идеи", "💡", "#7A6232", "#463D25", "Работа"),
            CustomList("launch", "Запуск приложения", "🚀", "#1FA85B", "#223E36", "Работа"),
            CustomList("medicine", "Медицина", "💊", "#B5A61C", "#414325", "Дом"),
            CustomList("recipes", "Рецепты", "🥐", "#75788A", "#353644", "Хобби"),
            CustomList("workouts", "Тренировки", "🏋️", "#C026D3", "#442648", "Хобби")
        )
    }

    fun getFolders(): List<String> {
        cachedFolders?.let { return it }
        synchronized(cacheLock) {
            cachedFolders?.let { return it }
            val raw = prefs.getString(KEY_FOLDERS, null)
            val parsed = if (raw.isNullOrBlank()) {
                val defaults = defaultFolders()
                persistFolders(defaults)
                defaults
            } else {
                runCatching {
                    val arr = JSONArray(raw)
                    val result = ArrayList<String>(arr.length())
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i).trim()
                        if (s.isNotEmpty() && s != FOLDER_ALL && s !in result) result.add(s)
                    }
                    if (result.isEmpty()) defaultFolders() else result
                }.getOrElse { defaultFolders() }
            }
            cachedFolders = parsed
            return parsed
        }
    }

    fun addFolder(name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty() || clean.equals(FOLDER_ALL, ignoreCase = true)) return false
        synchronized(cacheLock) {
            val current = getFolders().toMutableList()
            if (current.any { it.equals(clean, ignoreCase = true) }) return false
            current.add(clean)
            saveFolders(current)
            return true
        }
    }

    fun deleteFolder(name: String) {
        synchronized(cacheLock) {
            val current = getFolders().filterNot { it == name }
            saveFolders(current)
            // Списки удалённой папки остаются «Без папки» (видны во вкладке «Все»)
            val updatedLists = getLists().map {
                if (it.folder == name) it.copy(folder = NO_FOLDER) else it
            }
            saveLists(updatedLists)
        }
        val colors = readFolderColors()
        if (colors.remove(name) != null) writeFolderColors(colors)
        val members = readMembers()
        if (members.remove(name) != null) writeMembers(members)
    }

    private fun saveFolders(folders: List<String>) {
        cachedFolders = folders
        persistFolders(folders)
    }

    private fun persistFolders(folders: List<String>) {
        val arr = JSONArray()
        folders.forEach { arr.put(it) }
        prefs.edit().putString(KEY_FOLDERS, arr.toString()).apply()
    }

    fun getLists(): List<CustomList> {
        cachedLists?.let { return it }
        synchronized(cacheLock) {
            cachedLists?.let { return it }
            val raw = prefs.getString(KEY_LISTS, null)
            val parsed = if (raw.isNullOrBlank()) {
                val defaults = defaultLists()
                persistLists(defaults)
                defaults
            } else {
                runCatching {
                    val arr = JSONArray(raw)
                    val result = ArrayList<CustomList>(arr.length())
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val id = obj.optString("id")
                        val name = obj.optString("name")
                        if (id.isNotBlank() && name.isNotBlank()) {
                            result.add(
                                CustomList(
                                    id = id,
                                    name = name,
                                    icon = obj.optString("icon", "💡"),
                                    badgeColorHex = obj.optString("badgeColorHex", "#4B6BFF"),
                                    iconBgHex = obj.optString("iconBgHex", "#243054"),
                                    folder = obj.optString("folder", "Работа")
                                )
                            )
                        }
                    }
                    result
                }.getOrElse { defaultLists() }
            }
            cachedLists = parsed
            cachedListsById = parsed.associateBy { it.id }
            return parsed
        }
    }

    fun getListsById(): Map<String, CustomList> {
        cachedListsById?.let { return it }
        getLists()
        return cachedListsById ?: emptyMap()
    }

    fun findList(id: String?): CustomList? {
        if (id.isNullOrBlank()) return null
        return getListsById()[id]
    }

    fun addList(
        name: String,
        icon: String,
        colorPresetIndex: Int,
        folder: String
    ): CustomList {
        synchronized(cacheLock) {
            val preset = COLOR_PRESETS[colorPresetIndex.coerceIn(0, COLOR_PRESETS.lastIndex)]
            val item = CustomList(
                id = "list_" + System.currentTimeMillis() + "_" + (100..999).random(),
                name = name.trim(),
                icon = icon.ifBlank { "💡" },
                badgeColorHex = preset.first,
                iconBgHex = preset.second,
                folder = folder.ifBlank { getFolders().firstOrNull() ?: "Работа" }
            )
            val current = getLists().toMutableList()
            current.add(item)
            saveLists(current)
            return item
        }
    }

    /** Создание списка с произвольным цветом; [folder] может быть [NO_FOLDER]. */
    fun addListWithColor(name: String, icon: String, color: Int, folder: String): CustomList {
        synchronized(cacheLock) {
            val item = CustomList(
                id = "list_" + System.currentTimeMillis() + "_" + (100..999).random(),
                name = name.trim(),
                icon = icon.ifBlank { "💡" },
                badgeColorHex = hex(color),
                iconBgHex = hex(iconBgFor(color)),
                folder = folder
            )
            saveLists(getLists() + item)
            return item
        }
    }

    // ==================== Панель цветов фона (ровно 6 кружков) ====================

    /** 6 цветов панели «Выберите фон»; слоты можно заменить своим цветом через «+». */
    fun getPalette(): List<Int> = readPalette(KEY_PALETTE, Pal.LIST_BG_PRESETS)

    fun setPaletteSlot(index: Int, color: Int) = writePaletteSlot(KEY_PALETTE, Pal.LIST_BG_PRESETS, index, color)

    /** 5 цветов панели «Цвет папки». */
    fun getFolderPalette(): List<Int> = readPalette(KEY_FOLDER_PALETTE, Pal.FOLDER_PRESETS)

    fun setFolderPaletteSlot(index: Int, color: Int) = writePaletteSlot(KEY_FOLDER_PALETTE, Pal.FOLDER_PRESETS, index, color)

    private fun readPalette(key: String, defaults: List<Int>): List<Int> {
        val raw = prefs.getString(key, null) ?: return defaults
        val saved = runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { runCatching { Color.parseColor(arr.getString(it)) }.getOrNull() }
        }.getOrDefault(emptyList())
        return List(defaults.size) { i -> saved.getOrNull(i) ?: defaults[i] }
    }

    private fun writePaletteSlot(key: String, defaults: List<Int>, index: Int, color: Int) {
        val palette = readPalette(key, defaults).toMutableList()
        if (index !in palette.indices) return
        palette[index] = color
        val arr = JSONArray()
        palette.forEach { arr.put(hex(it)) }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    // ==================== Цвета и состав папок ====================

    private fun readFolderColors(): MutableMap<String, Int> {
        val raw = prefs.getString(KEY_FOLDER_COLORS, null) ?: return mutableMapOf()
        return runCatching {
            val o = JSONObject(raw)
            val map = mutableMapOf<String, Int>()
            o.keys().forEach { k -> runCatching { map[k] = Color.parseColor(o.getString(k)) } }
            map
        }.getOrDefault(mutableMapOf())
    }

    private fun writeFolderColors(map: Map<String, Int>) {
        val o = JSONObject()
        map.forEach { (k, v) -> o.put(k, hex(v)) }
        prefs.edit().putString(KEY_FOLDER_COLORS, o.toString()).apply()
    }

    /** Цвет папки; для «Все» и папок без своего цвета — цвет по умолчанию. */
    fun getFolderColor(name: String): Int {
        if (name == FOLDER_ALL) return Pal.SEG_ACTIVE_TEXT
        readFolderColors()[name]?.let { return it }
        return when (name) {
            "Работа" -> Pal.FOLDER_PRESETS[0]
            "Дом" -> Pal.FOLDER_GREEN
            "Хобби" -> Pal.FOLDER_PURPLE
            else -> {
                val idx = getFolders().indexOf(name).coerceAtLeast(0)
                Pal.FOLDER_PRESETS[idx % Pal.FOLDER_PRESETS.size]
            }
        }
    }

    fun setFolderColor(name: String, color: Int) {
        val map = readFolderColors()
        map[name] = color
        writeFolderColors(map)
    }

    fun reorderFolders(names: List<String>) {
        synchronized(cacheLock) {
            val current = getFolders()
            val ordered = names.filter { it in current }
            saveFolders(ordered + current.filter { it !in ordered })
        }
    }

    /** Переименование папки: списки и цвет переезжают вместе с ней. */
    fun renameFolder(old: String, new: String): Boolean {
        val clean = new.trim()
        if (clean.isEmpty() || clean.equals(FOLDER_ALL, true)) return false
        synchronized(cacheLock) {
            val current = getFolders()
            if (old !in current) return false
            if (clean == old) return true
            if (current.any { it != old && it.equals(clean, true) }) return false
            saveFolders(current.map { if (it == old) clean else it })
            saveLists(getLists().map { if (it.folder == old) it.copy(folder = clean) else it })
        }
        val colors = readFolderColors()
        colors.remove(old)?.let { colors[clean] = it }
        writeFolderColors(colors)
        val members = readMembers()
        members.remove(old)?.let { members[clean] = it }
        writeMembers(members)
        return true
    }

    private fun readMembers(): MutableMap<String, MutableSet<String>> {
        val raw = prefs.getString(KEY_FOLDER_MEMBERS, null) ?: return mutableMapOf()
        return runCatching {
            val o = JSONObject(raw)
            val map = mutableMapOf<String, MutableSet<String>>()
            o.keys().forEach { k ->
                val arr = o.getJSONArray(k)
                map[k] = (0 until arr.length()).map { arr.getString(it) }.toMutableSet()
            }
            map
        }.getOrDefault(mutableMapOf())
    }

    private fun writeMembers(map: Map<String, Set<String>>) {
        val o = JSONObject()
        map.forEach { (k, ids) -> if (ids.isNotEmpty()) o.put(k, JSONArray().apply { ids.forEach { put(it) } }) }
        prefs.edit().putString(KEY_FOLDER_MEMBERS, o.toString()).apply()
    }

    /** Список в папке: основная папка списка или добавлен в неё дополнительно. */
    fun isInFolder(list: CustomList, folder: String): Boolean =
        folder == FOLDER_ALL || list.folder == folder || list.id in (readMembers()[folder] ?: emptySet<String>())

    /** id списков папки в порядке «Моих списков». */
    fun folderListIds(folder: String): List<String> {
        val extra = readMembers()[folder] ?: emptySet<String>()
        return getLists().filter { it.folder == folder || it.id in extra }.map { it.id }
    }

    /**
     * Состав папки. Списки «Без папки» получают её как основную, списки из других папок
     * добавляются дополнительно (остаются и там). Убранные из основной папки — «Без папки».
     */
    fun setFolderLists(folder: String, listIds: Set<String>) {
        val extras = mutableSetOf<String>()
        synchronized(cacheLock) {
            saveLists(getLists().map {
                when {
                    it.folder == folder && it.id !in listIds -> it.copy(folder = NO_FOLDER)
                    it.id in listIds && it.folder == NO_FOLDER -> it.copy(folder = folder)
                    else -> it
                }
            })
            getLists().forEach { if (it.id in listIds && it.folder != folder) extras.add(it.id) }
        }
        val members = readMembers()
        members[folder] = extras
        writeMembers(members)
    }

    fun countListsIn(folder: String): Int =
        if (folder == FOLDER_ALL) getLists().size else folderListIds(folder).size

    fun updateList(updated: CustomList) {
        synchronized(cacheLock) {
            val current = getLists().map { if (it.id == updated.id) updated else it }
            saveLists(current)
        }
    }

    fun deleteList(id: String) {
        synchronized(cacheLock) {
            val current = getLists().filterNot { it.id == id }
            saveLists(current)
        }
    }

    private fun saveLists(lists: List<CustomList>) {
        cachedLists = lists
        cachedListsById = lists.associateBy { it.id }
        persistLists(lists)
    }

    private fun persistLists(lists: List<CustomList>) {
        val arr = JSONArray()
        for (l in lists) {
            arr.put(
                JSONObject().apply {
                    put("id", l.id)
                    put("name", l.name)
                    put("icon", l.icon)
                    put("badgeColorHex", l.badgeColorHex)
                    put("iconBgHex", l.iconBgHex)
                    put("folder", l.folder)
                }
            )
        }
        prefs.edit().putString(KEY_LISTS, arr.toString()).apply()
    }

    // ==================== Слоты главного экрана (смарт-списки) ====================

    /**
     * Верхний блок главного экрана: упорядоченные смарт-списки (вкл/выкл) и
     * пользовательские списки, перенесённые в блок (ключ «list:<id>», всегда включены).
     */
    fun getHomeSlots(): List<HomeSlot> {
        val known = getListsById()
        val raw = prefs.getString(KEY_HOME_SLOTS, null)
        val parsed = mutableListOf<HomeSlot>()
        if (!raw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    parsed.add(HomeSlot(o.optString("k"), o.optBoolean("e", true)))
                }
            }
        }
        val seen = HashSet<String>()
        val result = parsed.filter { slot ->
            val ok = when {
                slot.isCustom -> slot.listId in known
                else -> HomeSmart.byKey(slot.key) != null
            }
            ok && seen.add(slot.key)
        }.toMutableList()
        // Недостающие смарт-списки добавляем в конец (включёнными, если есть место)
        for (def in HomeSmart.ALL) {
            if (def.key !in seen) {
                val enabledNow = result.count { it.enabled }
                result.add(HomeSlot(def.key, enabledNow < MAX_HOME_SLOTS))
            }
        }
        return result
    }

    fun saveHomeSlots(slots: List<HomeSlot>) {
        val arr = JSONArray()
        for (slot in slots) {
            arr.put(JSONObject().apply {
                put("k", slot.key)
                put("e", slot.enabled)
            })
        }
        prefs.edit().putString(KEY_HOME_SLOTS, arr.toString()).apply()
    }

    /** Новый порядок пользовательских списков (id, которых нет в [ids], остаются в конце). */
    fun reorderLists(ids: List<String>) {
        synchronized(cacheLock) {
            val byId = getLists().associateBy { it.id }
            val ordered = ids.mapNotNull { byId[it] }
            val rest = getLists().filter { it.id !in ids }
            saveLists(ordered + rest)
        }
    }
}
