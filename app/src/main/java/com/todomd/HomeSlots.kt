package com.todomd

/** Слот верхнего блока главного экрана: смарт-список или перенесённый пользовательский список. */
data class HomeSlot(val key: String, val enabled: Boolean) {
    val isCustom: Boolean get() = key.startsWith(CUSTOM_PREFIX)
    val listId: String get() = key.removePrefix(CUSTOM_PREFIX)

    companion object {
        const val CUSTOM_PREFIX = "list:"
        fun custom(listId: String) = HomeSlot(CUSTOM_PREFIX + listId, true)
    }
}

/** Описание встроенных смарт-списков: ключ, название, иконка и акцентный цвет. */
object HomeSmart {
    const val TODAY = "TODAY"
    const val SCHEDULED = "SCHEDULED"
    const val INBOX = "INBOX"
    const val ALL_TASKS = "ALL"
    const val URGENT = "URGENT"
    const val STARRED = "STARRED"
    const val MED = "MED"
    const val DONE = "DONE"

    data class Def(
        val key: String,
        val title: String,
        val iconRes: Int,
        val accent: Int,
        val badgeText: Int = Pal.TEXT
    )

    val ALL: List<Def> = listOf(
        Def(TODAY, "Сегодня", R.drawable.ic_home_today, Pal.BLUE),
        Def(SCHEDULED, "Запланировано", R.drawable.ic_home_planned, Pal.PURPLE),
        Def(INBOX, "Входящие", R.drawable.ic_home_inbox, Pal.AMBER, Pal.BADGE_DARK_TEXT),
        Def(ALL_TASKS, "Все", R.drawable.ic_layers, Pal.SLATE),
        Def(URGENT, "Срочные", R.drawable.ic_alarm_clock, Pal.RED),
        Def(STARRED, "Важное", R.drawable.ic_flag, Pal.ORANGE),
        Def(MED, "Медкарта", R.drawable.ic_medical, Pal.ROSE),
        Def(DONE, "Завершено", R.drawable.ic_check_round, Pal.GREEN)
    )

    private val BY_KEY = ALL.associateBy { it.key }

    fun byKey(key: String): Def? = BY_KEY[key]
}
