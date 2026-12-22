package com.todomd

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * «Списки»: настройка верхнего блока главного экрана и пользовательских списков.
 *
 * Верхний блок — смарт-списки (чекбокс = видимость на главной, перетаскивание = порядок)
 * и перенесённые туда пользовательские списки. Включённых карточек — не больше [ListStore.MAX_HOME_SLOTS].
 * Нижний блок «Мои списки» — удаление, переименование («i») и сортировка.
 * Все изменения применяются только по кнопке ✓.
 */
class ListsSettingsActivity : Activity() {

    /** Строка экрана. [listId] != null — пользовательский список (для нового — временный id). */
    private class Item(
        val smartKey: String?,
        val listId: String?,
        var name: String,
        var emoji: String,
        var iconBg: Int,
        var enabled: Boolean,
        val isNew: Boolean = false,
        var color: Int = 0,
        var folder: String = ""
    ) {
        val isHeader: Boolean get() = smartKey == null && listId == null
        val isSmart: Boolean get() = smartKey != null
        val isCustom: Boolean get() = listId != null
    }

    private lateinit var store: Store
    private lateinit var listStore: ListStore
    private lateinit var recycler: RecyclerView
    private lateinit var adapter: RowsAdapter
    private lateinit var touchHelper: ItemTouchHelper

    private val items = mutableListOf<Item>()
    private val deletedIds = mutableSetOf<String>()
    private var dirty = false
    private var saving = false
    private var newCounter = 0

    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    companion object {
        private const val TYPE_ROW = 0
        private const val TYPE_HEADER = 1
        private const val RADIUS = 18
        private const val NEW_PREFIX = "new:"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store.get(this)
        listStore = ListStore.get(this)
        setupSystemBars()
        loadItems()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Pal.BG)
        }

        // Шапка: «Списки» + круглые кнопки «новый список» и «сохранить»
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(12), dp(16), dp(16))
        }
        headerRow.addView(
            label("Списки", 28f, Pal.TEXT, bold = true).apply { letterSpacing = -0.02f },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        headerRow.addView(circleButton(R.drawable.ic_list_add, Pal.CHIP_BG, Pal.TEXT) { addNewList() },
            LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(10) })
        headerRow.addView(circleButton(R.drawable.ic_check_bold, Pal.BLUE, Color.WHITE) { save() },
            LinearLayout.LayoutParams(dp(44), dp(44)))
        root.addView(headerRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        adapter = RowsAdapter()
        recycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@ListsSettingsActivity)
            adapter = this@ListsSettingsActivity.adapter
            itemAnimator?.changeDuration = 0
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding(dp(16), 0, dp(16), dp(24))
        }
        touchHelper = ItemTouchHelper(DragCallback())
        touchHelper.attachToRecyclerView(recycler)
        root.addView(recycler, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            headerRow.setPadding(dp(20) + bars.left, dp(12) + bars.top, dp(16) + bars.right, dp(16))
            recycler.setPadding(dp(16) + bars.left, 0, dp(16) + bars.right, dp(24) + bars.bottom)
            insets
        }
        setContentView(root)
    }

    override fun onDestroy() {
        uiScope.cancel()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (dirty && !saving) {
            PaperModal.confirm(
                this,
                "Выйти без сохранения?",
                "Изменения в списках не будут сохранены.",
                confirmText = "Выйти"
            ) { finish() }
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    // ==================== Данные ====================

    private fun loadItems() {
        items.clear()
        val lists = listStore.getLists()
        val byId = lists.associateBy { it.id }
        val slots = listStore.getHomeSlots()
        val promoted = mutableSetOf<String>()
        for (slot in slots) {
            if (slot.isCustom) {
                val list = byId[slot.listId] ?: continue
                promoted.add(list.id)
                items.add(Item(null, list.id, list.name, list.icon, list.iconBgColor(), enabled = true,
                    color = list.badgeColor(), folder = list.folder))
            } else {
                val def = HomeSmart.byKey(slot.key) ?: continue
                items.add(Item(def.key, null, def.title, "", def.accent, slot.enabled))
            }
        }
        items.add(Item(null, null, "Мои списки", "", 0, false)) // заголовок
        for (list in lists) {
            if (list.id in promoted) continue
            items.add(Item(null, list.id, list.name, list.icon, list.iconBgColor(), enabled = false,
                color = list.badgeColor(), folder = list.folder))
        }
    }

    private fun headerIndex(): Int = items.indexOfFirst { it.isHeader }

    private fun enabledTopCount(): Int {
        val h = headerIndex()
        return items.subList(0, h).count { it.enabled }
    }

    private fun hasRoom(): Boolean = enabledTopCount() < ListStore.MAX_HOME_SLOTS

    private fun limitToast() = paperToast("На главной можно показать не больше ${ListStore.MAX_HOME_SLOTS} списков")

    // ==================== Действия ====================

    private fun toggle(item: Item) {
        val pos = items.indexOf(item)
        if (pos < 0) return
        if (item.isCustom) {
            // Пользовательский список в верхнем блоке: снять галочку = вернуть в «Мои списки»
            items.removeAt(pos)
            item.enabled = false
            val h = headerIndex()
            items.add(h + 1, item)
            dirty = true
            adapter.notifyDataSetChanged()
            return
        }
        if (!item.enabled && !hasRoom()) {
            limitToast()
            return
        }
        item.enabled = !item.enabled
        dirty = true
        adapter.notifyItemChanged(pos)
    }

    private fun addNewList() {
        ListEditor.show(this, ListEditor.newDraft()) { d ->
            newCounter++
            val item = Item(null, NEW_PREFIX + newCounter, d.name, d.icon, ListStore.iconBgFor(d.color),
                enabled = false, isNew = true, color = d.color, folder = d.folder)
            items.add(headerIndex() + 1, item)
            dirty = true
            adapter.notifyDataSetChanged()
        }
    }

    /** «i»: настройки списка — тот же редактор, что и при создании. */
    private fun rename(item: Item) {
        val draft = ListEditor.Draft(item.name, item.emoji, item.color, item.folder)
        ListEditor.show(this, draft, title = "Настройки списка") { d ->
            if (d == draft) return@show
            item.name = d.name
            item.emoji = d.icon
            item.color = d.color
            item.iconBg = ListStore.iconBgFor(d.color)
            item.folder = d.folder
            dirty = true
            val pos = items.indexOf(item)
            if (pos >= 0) adapter.notifyItemChanged(pos)
        }
    }

    private fun remove(item: Item) {
        PaperModal.confirm(
            this,
            "Удалить список «${item.name}»?",
            "Задачи из списка останутся и переместятся во «Входящие».",
            confirmText = "Удалить"
        ) {
            val pos = items.indexOf(item)
            if (pos < 0) return@confirm
            items.removeAt(pos)
            if (!item.isNew) item.listId?.let { deletedIds.add(it) }
            dirty = true
            adapter.notifyDataSetChanged()
        }
    }

    private fun save() {
        if (saving) return
        saving = true
        uiScope.launch {
            // 1. Удаления
            for (id in deletedIds) {
                runCatching { store.clearListAssignment(id) }
                listStore.deleteList(id)
            }
            // 2. Новые списки → реальные id
            val realIds = HashMap<String, String>()
            for (item in items) {
                if (item.isNew && item.listId != null) {
                    val created = listStore.addListWithColor(item.name, item.emoji, item.color, item.folder)
                    realIds[item.listId] = created.id
                }
            }
            // 3. Переименования
            val existing = listStore.getListsById()
            for (item in items) {
                if (!item.isCustom || item.isNew) continue
                val list = existing[item.listId] ?: continue
                val badgeHex = ListStore.hex(item.color)
                val changed = list.name != item.name || list.icon != item.emoji ||
                    !list.badgeColorHex.equals(badgeHex, true) || list.folder != item.folder
                if (changed) {
                    val colorChanged = !list.badgeColorHex.equals(badgeHex, true)
                    listStore.updateList(list.copy(
                        name = item.name,
                        icon = item.emoji,
                        folder = item.folder,
                        badgeColorHex = if (colorChanged) badgeHex else list.badgeColorHex,
                        iconBgHex = if (colorChanged) ListStore.hex(ListStore.iconBgFor(item.color)) else list.iconBgHex
                    ))
                }
            }
            // 4. Верхний блок и порядок пользовательских списков
            val h = headerIndex()
            val slots = items.subList(0, h).map { item ->
                if (item.isSmart) HomeSlot(item.smartKey!!, item.enabled)
                else HomeSlot.custom(realIds[item.listId] ?: item.listId!!)
            }
            listStore.saveHomeSlots(slots)
            val order = items.filter { it.isCustom }.map { realIds[it.listId] ?: it.listId!! }
            listStore.reorderLists(order)
            dirty = false
            paperToast("Списки сохранены")
            finish()
        }
    }

    // ==================== UI-строки ====================

    private fun circleButton(iconRes: Int, fill: Int, tint: Int, onClick: () -> Unit): View =
        FrameLayout(this).apply {
            background = circleBg(fill)
            foreground = ripple()
            isClickable = true
            setOnClickListener { onClick() }
            addView(ImageView(context).apply {
                setImageResource(iconRes)
                setColorFilter(tint)
            }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        }

    private fun sectionBg(fill: Int, first: Boolean, last: Boolean): GradientDrawable {
        val r = dp(RADIUS).toFloat()
        val top = if (first) r else 0f
        val bottom = if (last) r else 0f
        return GradientDrawable().apply {
            setColor(fill)
            cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
        }
    }

    private inner class RowHolder(val root: LinearLayout) : RecyclerView.ViewHolder(root) {
        val leftBox = FrameLayout(this@ListsSettingsActivity)
        val leftIcon = ImageView(this@ListsSettingsActivity)
        val leftBar = View(this@ListsSettingsActivity)
        val iconBox = FrameLayout(this@ListsSettingsActivity)
        val iconImage = ImageView(this@ListsSettingsActivity)
        val iconDay = TextView(this@ListsSettingsActivity)
        val iconEmoji = TextView(this@ListsSettingsActivity)
        val title: TextView = label("", 17f, Pal.TEXT)
        val info = ImageView(this@ListsSettingsActivity)
        val vDivider = View(this@ListsSettingsActivity)
        val handle = ImageView(this@ListsSettingsActivity)
        val bottomDivider = View(this@ListsSettingsActivity)
        var item: Item? = null
    }

    private fun createRowHolder(): RowHolder {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val h = RowHolder(root)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(12), 0)
        }

        // Слева: чекбокс / красный минус
        h.leftIcon.apply { setColorFilter(Color.WHITE) }
        h.leftBox.addView(h.leftIcon, FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
        h.leftBar.background = roundBg(Color.WHITE, 2)
        h.leftBox.addView(h.leftBar, FrameLayout.LayoutParams(dp(11), dp(2), Gravity.CENTER))
        h.leftBox.isClickable = true
        row.addView(h.leftBox, LinearLayout.LayoutParams(dp(26), dp(26)))

        // Иконка списка
        h.iconImage.setPadding(dp(7), dp(7), dp(7), dp(7))
        h.iconBox.addView(h.iconImage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        h.iconDay.apply {
            textSize = 8.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(0, dp(5), 0, 0)
        }
        h.iconBox.addView(h.iconDay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        h.iconEmoji.apply {
            textSize = 17f
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        h.iconBox.addView(h.iconEmoji, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        row.addView(h.iconBox, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(14) })

        h.title.apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        row.addView(h.title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(14)
            marginEnd = dp(8)
        })

        // Справа: «i», вертикальный разделитель, ручка перетаскивания
        h.info.apply {
            setImageResource(R.drawable.ic_info)
            setColorFilter(Pal.BLUE)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = ripple()
        }
        row.addView(h.info, LinearLayout.LayoutParams(dp(36), dp(36)))
        h.vDivider.setBackgroundColor(Pal.DIVIDER)
        row.addView(h.vDivider, LinearLayout.LayoutParams(dp(1), dp(30)).apply {
            marginStart = dp(8)
            marginEnd = dp(4)
        })
        h.handle.apply {
            setImageResource(R.drawable.ic_drag)
            setColorFilter(Pal.DIM)
            setPadding(dp(7), dp(7), dp(7), dp(7))
        }
        row.addView(h.handle, LinearLayout.LayoutParams(dp(38), dp(38)))

        root.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(61)))
        h.bottomDivider.setBackgroundColor(Pal.DIVIDER)
        root.addView(h.bottomDivider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
            marginStart = dp(104)
        })
        root.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        h.leftBox.setOnClickListener {
            val item = h.item ?: return@setOnClickListener
            if (item.isSmart || items.indexOf(item) < headerIndex()) toggle(item) else remove(item)
        }
        h.info.setOnClickListener { h.item?.let { rename(it) } }
        h.handle.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) touchHelper.startDrag(h)
            false
        }
        return h
    }

    private fun bindRow(h: RowHolder, pos: Int) {
        val item = items[pos]
        h.item = item
        val hIdx = headerIndex()
        val inTop = pos < hIdx
        val first = if (inTop) pos == 0 else pos == hIdx + 1
        val last = if (inTop) pos == hIdx - 1 else pos == items.lastIndex
        h.root.background = sectionBg(Pal.CARD, first, last)
        h.root.setPadding(0, 0, 0, 0)
        h.bottomDivider.visibility = if (last) View.INVISIBLE else View.VISIBLE
        h.title.typeface = Typeface.DEFAULT

        // Левый элемент
        if (inTop) {
            val checked = item.enabled
            h.leftBox.background = if (checked) circleBg(Pal.BLUE) else ringCircleBg(Pal.SYNTAX, 1.6f)
            h.leftIcon.setImageResource(R.drawable.ic_check_bold)
            h.leftIcon.visibility = if (checked) View.VISIBLE else View.GONE
            h.leftBar.visibility = View.GONE
        } else {
            h.leftBox.background = circleBg(Pal.RED)
            h.leftIcon.visibility = View.GONE
            h.leftBar.visibility = View.VISIBLE
        }

        // Иконка
        if (item.isSmart) {
            val def = HomeSmart.byKey(item.smartKey!!)
            h.iconBox.background = roundBg(withAlpha(item.iconBg, 0.18f), 10)
            h.iconImage.visibility = View.VISIBLE
            h.iconImage.setImageResource(def?.iconRes ?: R.drawable.ic_layers)
            h.iconImage.setColorFilter(item.iconBg)
            h.iconEmoji.visibility = View.GONE
            if (item.smartKey == HomeSmart.TODAY) {
                h.iconDay.visibility = View.VISIBLE
                h.iconDay.text = LocalDate.now().dayOfMonth.toString()
                h.iconDay.setTextColor(item.iconBg)
            } else {
                h.iconDay.visibility = View.GONE
            }
        } else {
            h.iconBox.background = circleBg(item.iconBg)
            h.iconImage.visibility = View.GONE
            h.iconDay.visibility = View.GONE
            h.iconEmoji.visibility = View.VISIBLE
            h.iconEmoji.text = item.emoji
        }
        h.iconBox.alpha = if (inTop && !item.enabled) 0.55f else 1f

        h.title.text = item.name
        h.title.setTextColor(if (inTop && !item.enabled) Pal.DIM else Pal.TEXT)

        val showInfo = item.isCustom
        h.info.visibility = if (showInfo) View.VISIBLE else View.GONE
        h.vDivider.visibility = if (showInfo) View.VISIBLE else View.GONE
    }

    private fun withAlpha(color: Int, alpha: Float): Int =
        Color.argb((alpha * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))

    private inner class HeaderHolder(v: TextView) : RecyclerView.ViewHolder(v)

    private inner class RowsAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount(): Int = items.size
        override fun getItemViewType(position: Int): Int = if (items[position].isHeader) TYPE_HEADER else TYPE_ROW

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
            if (viewType == TYPE_HEADER) {
                HeaderHolder(label("Мои списки", 17f, Pal.TEXT, bold = true).apply {
                    setPadding(dp(4), dp(24), dp(4), dp(10))
                    layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                })
            } else {
                createRowHolder()
            }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            if (holder is RowHolder) bindRow(holder, position)
        }
    }

    // ==================== Перетаскивание ====================

    private inner class DragCallback : ItemTouchHelper.Callback() {
        override fun isLongPressDragEnabled(): Boolean = false
        override fun isItemViewSwipeEnabled(): Boolean = false

        override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int =
            if (vh is RowHolder) makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) else 0

        override fun canDropOver(rv: RecyclerView, current: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            val from = current.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            if (from < 0 || to < 0) return false
            val item = items[from]
            val h = headerIndex()
            if (item.isSmart) return to < h
            // Пользовательский список: подъём через заголовок — только если в верхнем блоке есть место
            if (from > h && to <= h) return hasRoom()
            return true
        }

        override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            val from = vh.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            if (from < 0 || to < 0) return false
            val item = items.removeAt(from)
            items.add(to, item)
            // Пользовательский список в верхнем блоке всегда показан на главной
            if (item.isCustom) item.enabled = items.indexOf(item) < headerIndex()
            adapter.notifyItemMoved(from, to)
            dirty = true
            return true
        }

        override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) = Unit

        override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, actionState: Int) {
            super.onSelectedChanged(vh, actionState)
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && vh is RowHolder) {
                vh.root.background = roundBg(Pal.TAG_BG, RADIUS)
                vh.bottomDivider.visibility = View.INVISIBLE
                vh.title.typeface = Typeface.DEFAULT_BOLD
                vh.root.translationZ = dp(8).toFloat()
            }
        }

        override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
            super.clearView(rv, vh)
            vh.itemView.translationZ = 0f
            rv.post { adapter.notifyDataSetChanged() }
        }
    }
}
