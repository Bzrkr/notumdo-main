package com.todomd

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * «Папки со списками»: «Все» (основная), пользовательские папки с удалением и сортировкой,
 * создание новой папки. Нажатие на папку открывает «Настроить папку».
 */
class FoldersActivity : Activity() {
    private lateinit var listStore: ListStore
    private lateinit var adapter: FoldersAdapter
    private lateinit var touchHelper: ItemTouchHelper
    private lateinit var allCount: TextView
    private lateinit var scroll: ScrollView
    private val folders = mutableListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        listStore = ListStore.get(this)
        setupSystemBars()

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }

        // Шапка: ‹ Папки со списками … Готово
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(icon(R.drawable.ic_back, Pal.LINK_BLUE, box = 40, pad = 9) { finish() })
        header.addView(label("Папки со списками", 21f, Pal.TEXT, bold = true).apply { setSingleLine(true) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        header.addView(label("Готово", 16.5f, Pal.LINK_BLUE, bold = true).apply {
            setPadding(dp(10), dp(8), dp(4), dp(8))
            background = ripple()
            isClickable = true
            setOnClickListener { finish() }
        })
        col.addView(header, LinearLayout.LayoutParams(MATCH, WRAP))

        // Иллюстрация + подзаголовок
        col.addView(ImageView(this).apply { setImageResource(R.drawable.ic_folders_hero) },
            LinearLayout.LayoutParams(dp(76), dp(64)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(18)
            })
        col.addView(label("Создавайте папки с нужными списками\nи быстро переключайтесь между ними.", 14.5f, Pal.DIM).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(12), 0, dp(20))
        }, LinearLayout.LayoutParams(MATCH, WRAP))

        col.addView(label("Мои папки", 15f, Pal.LINK_BLUE, bold = true).apply {
            setPadding(dp(4), 0, 0, dp(10))
        })

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(Pal.CARD, 18)
            setPadding(0, dp(4), 0, dp(4))
        }

        // «Все» — основная, без удаления и сортировки
        val allRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
        }
        allRow.addView(folderIcon(Pal.SEG_ACTIVE_TEXT), LinearLayout.LayoutParams(dp(34), dp(34)))
        val allTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        allTexts.addView(label(ListStore.FOLDER_ALL, 16.5f, Pal.TEXT, bold = true))
        allCount = label("", 13f, Pal.DIM)
        allTexts.addView(allCount)
        allRow.addView(allTexts, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(14) })
        allRow.addView(label("Основная", 12.5f, Pal.DIM, bold = true).apply {
            background = roundBg(Pal.TAG_BG, 8)
            setPadding(dp(8), dp(3), dp(8), dp(4))
        })
        card.addView(allRow, LinearLayout.LayoutParams(MATCH, dp(62)))

        adapter = FoldersAdapter()
        val recycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@FoldersActivity)
            adapter = this@FoldersActivity.adapter
            isNestedScrollingEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            itemAnimator?.changeDuration = 0
        }
        touchHelper = ItemTouchHelper(DragCallback())
        touchHelper.attachToRecyclerView(recycler)
        card.addView(recycler, LinearLayout.LayoutParams(MATCH, WRAP))

        // «+ Создать новую папку»
        card.addView(insetDivider())
        val createRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(14), 0)
            isClickable = true
            foreground = ripple()
            setOnClickListener { FolderEditor.show(this@FoldersActivity, null) { reload() } }
        }
        createRow.addView(FrameLayout(this).apply {
            background = circleBg(Pal.LINK_BLUE)
            addView(ImageView(this@FoldersActivity).apply {
                setImageResource(R.drawable.ic_add)
                setColorFilter(Color.WHITE)
            }, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(30), dp(30)))
        createRow.addView(label("Создать новую папку", 16.5f, Pal.LINK_BLUE, bold = true),
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(16) })
        card.addView(createRow, LinearLayout.LayoutParams(MATCH, dp(60)))
        col.addView(card, LinearLayout.LayoutParams(MATCH, WRAP))

        col.addView(label("Нажмите на папку, чтобы изменить состав списков,\nили потяните за полоски справа для сортировки.", 13f, Pal.DIM).apply {
            setLineSpacing(0f, 1.2f)
            setPadding(dp(6), dp(12), dp(6), 0)
        })

        scroll = ScrollView(this).apply {
            setBackgroundColor(Pal.BG)
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(col)
        }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            col.setPadding(dp(16) + bars.left, dp(8) + bars.top, dp(16) + bars.right, dp(24) + bars.bottom)
            insets
        }
        setContentView(scroll)
        reload()
    }

    private fun reload() {
        folders.clear()
        folders.addAll(listStore.getFolders())
        allCount.text = listsCountText(listStore.countListsIn(ListStore.FOLDER_ALL))
        adapter.notifyDataSetChanged()
    }

    private fun listsCountText(n: Int): String {
        val m10 = n % 10
        val m100 = n % 100
        val word = when {
            m10 == 1 && m100 != 11 -> "список"
            m10 in 2..4 && m100 !in 12..14 -> "списка"
            else -> "списков"
        }
        return "$n $word"
    }

    private fun folderIcon(color: Int): View = FrameLayout(this).apply {
        background = roundBg(FolderTabs.activeBg(color), 10)
        addView(ImageView(this@FoldersActivity).apply {
            setImageResource(R.drawable.ic_folder)
            setColorFilter(color)
        }, FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER))
    }

    private fun insetDivider(): View = View(this).apply { setBackgroundColor(Pal.DIVIDER) }.also {
        it.layoutParams = LinearLayout.LayoutParams(MATCH, 1).apply { marginStart = dp(62); marginEnd = dp(14) }
    }

    private fun confirmDelete(name: String) {
        PaperModal.confirm(
            this,
            "Удалить папку «$name»?",
            "Списки из папки сохранятся и будут видны во вкладке «Все».",
            confirmText = "Удалить"
        ) {
            listStore.deleteFolder(name)
            paperToast("Папка «$name» удалена")
            reload()
        }
    }

    // ==================== Список папок ====================

    private inner class Holder(val root: LinearLayout) : RecyclerView.ViewHolder(root) {
        val iconBox = FrameLayout(this@FoldersActivity)
        val iconImg = ImageView(this@FoldersActivity)
        val title: TextView = label("", 16.5f, Pal.TEXT, bold = true)
        val count: TextView = label("", 13f, Pal.DIM)
        val trash: ImageView = icon(R.drawable.ic_trash_line, Pal.DIM, box = 40, pad = 10)
        val handle: ImageView = icon(R.drawable.ic_drag, Pal.DIM, box = 40, pad = 9)
        var name: String = ""
    }

    private inner class FoldersAdapter : RecyclerView.Adapter<Holder>() {
        override fun getItemCount(): Int = folders.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val root = LinearLayout(this@FoldersActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            }
            val h = Holder(root)
            root.addView(insetDivider())
            val row = LinearLayout(this@FoldersActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, dp(6), 0)
                isClickable = true
                background = ripple()
            }
            h.iconImg.setImageResource(R.drawable.ic_folder)
            h.iconBox.addView(h.iconImg, FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER))
            row.addView(h.iconBox, LinearLayout.LayoutParams(dp(34), dp(34)))
            val texts = LinearLayout(this@FoldersActivity).apply { orientation = LinearLayout.VERTICAL }
            h.title.setSingleLine(true)
            texts.addView(h.title)
            texts.addView(h.count)
            row.addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(14) })
            row.addView(h.trash)
            row.addView(h.handle)
            root.addView(row, LinearLayout.LayoutParams(MATCH, dp(62)))

            row.setOnClickListener { FolderEditor.show(this@FoldersActivity, h.name) { reload() } }
            h.trash.setOnClickListener { confirmDelete(h.name) }
            h.handle.setOnTouchListener { _, ev ->
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                    scroll.requestDisallowInterceptTouchEvent(true)
                    touchHelper.startDrag(h)
                }
                false
            }
            return h
        }

        override fun onBindViewHolder(h: Holder, position: Int) {
            val name = folders[position]
            h.name = name
            val color = listStore.getFolderColor(name)
            h.iconBox.background = roundBg(FolderTabs.activeBg(color), 10)
            h.iconImg.setColorFilter(color)
            h.title.text = name
            h.title.typeface = Typeface.DEFAULT_BOLD
            h.count.text = listsCountText(listStore.countListsIn(name))
            h.root.background = null
        }
    }

    private inner class DragCallback : ItemTouchHelper.Callback() {
        override fun isLongPressDragEnabled(): Boolean = false
        override fun isItemViewSwipeEnabled(): Boolean = false

        override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int =
            makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0)

        override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            val from = vh.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            if (from < 0 || to < 0) return false
            folders.add(to, folders.removeAt(from))
            adapter.notifyItemMoved(from, to)
            return true
        }

        override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) = Unit

        override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, actionState: Int) {
            super.onSelectedChanged(vh, actionState)
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && vh is Holder) {
                vh.root.background = roundBg(Pal.TAG_BG, 14)
            }
        }

        override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
            super.clearView(rv, vh)
            (vh as? Holder)?.root?.background = null
            scroll.requestDisallowInterceptTouchEvent(false)
            listStore.reorderFolders(folders.toList())
        }
    }
}
