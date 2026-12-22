package com.todomd

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime

/** «Завершённые»: карточки с зачёркнутым названием, датой выполнения и временем завершения. */
class CompletedActivity : Activity() {
    private lateinit var store: Store
    private lateinit var adapter: TaskAdapter
    private lateinit var sortLabel: TextView
    private lateinit var sortRow: LinearLayout
    private lateinit var emptyView: TextView
    private lateinit var searchHeader: SearchableHeader
    private var searchJob: Job? = null
    private var loadJob: Job? = null
    private val searchScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var sort = 0
    private val sorts = arrayOf("дате выполнения", "дате завершения", "названию")
    private var loadedCount = 0
    private var hasMore = true
    private var isLoading = false

    companion object {
        private const val PAGE_SIZE = 50
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store.get(this)

        adapter = TaskAdapter(
            this, Mode.DONE,
            onCheck = { t ->
                searchScope.launch {
                    withContext(Dispatchers.IO) { store.restore(t.id) }
                    paperToast("Возвращено в «Запланировано»")
                    reload()
                }
            },
            onStar = { item ->
                searchScope.launch {
                    withContext(Dispatchers.IO) { store.toggleStar(item.id) }
                    reload()
                }
            },
            onOpen = { startActivity(Intent(this, TaskActivity::class.java).putExtra("id", it.id)) },
            onEmptyChanged = { isEmpty ->
                emptyView.visibility = if (isEmpty) View.VISIBLE else View.GONE
            }
        )

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Pal.BG)
            fitsSystemWindows = true
        }

        searchHeader = searchableHeader(
            title = "Завершённые",
            color = Pal.TEXT,
            back = true,
            hint = "Поиск в завершённых",
            onSearchOpen = {
                sortRow.visibility = View.GONE
                emptyView.text = "Ничего не найдено"
            },
            onSearchClose = {
                sortRow.visibility = View.VISIBLE
                emptyView.text = "Пока нет завершённых задач"
                reload()
            },
            onQueryChange = { q -> performSearch(q) },
            menu = { v ->
                showPaperMenu(
                    v,
                    listOf(
                        PaperMenuItem("Очистить (в корзину)", R.drawable.ic_delete) {
                            confirmClear()
                        }
                    )
                )
            }
        )
        root.addView(searchHeader.view)

        sortLabel = label("", 13f, Pal.DIM, mono = true).apply {
            setPadding(dp(16), dp(10), dp(8), dp(10))
            setOnClickListener { showSortMenu(it) }
        }
        sortRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = roundStrokeBg(Pal.CARD, Pal.DIVIDER, 1f, 8)
        }
        sortRow.addView(sortLabel, LinearLayout.LayoutParams(0, WRAP, 1f))
        sortRow.addView(icon(R.drawable.ic_close, Pal.DIM) {
            sort = 0
            reload()
        })
        root.addView(sortRow, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            setMargins(dp(16), dp(8), dp(16), dp(8))
        })

        emptyView = label("Пока нет завершённых задач", 15f, Pal.SYNTAX).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        val lm = LinearLayoutManager(this)
        val list = RecyclerView(this).apply {
            layoutManager = lm
            adapter = this@CompletedActivity.adapter
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    val isSearching = ::searchHeader.isInitialized && searchHeader.isSearchOpen && searchHeader.query.isNotBlank()
                    val totalItemCount = lm.itemCount
                    val lastVisible = lm.findLastVisibleItemPosition()
                    if (!isSearching && !isLoading && hasMore && totalItemCount > 0 &&
                        lastVisible >= totalItemCount - 5
                    ) {
                        loadNextPage()
                    }
                }
            })
        }
        val frame = FrameLayout(this)
        frame.addView(list, FrameLayout.LayoutParams(MATCH, MATCH))
        frame.addView(emptyView, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(frame, LinearLayout.LayoutParams(MATCH, 0, 1f))

        setContentView(root)

        savedInstanceState?.let { b ->
            sort = b.getInt("sort", 0)
            if (b.getBoolean("search_open", false)) {
                searchHeader.openSearch()
                val q = b.getString("search_query", "")
                if (q.isNotEmpty()) {
                    searchHeader.setQuery(q)
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("sort", sort)
        if (::searchHeader.isInitialized) {
            outState.putBoolean("search_open", searchHeader.isSearchOpen)
            outState.putString("search_query", searchHeader.query)
        }
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    private fun reload() {
        sortLabel.text = "Сортировка по ${sorts[sort]} ▾"
        if (::searchHeader.isInitialized && searchHeader.isSearchOpen && searchHeader.query.isNotBlank()) {
            performSearch(searchHeader.query, debounce = false)
            return
        }
        searchJob?.cancel()
        loadJob?.cancel()
        loadedCount = 0
        hasMore = true
        isLoading = true
        loadJob = searchScope.launch {
            try {
                val items = store.doneListItems(sort, PAGE_SIZE, 0)
                adapter.set(items, "")
                loadedCount = items.size
                hasMore = items.size == PAGE_SIZE
            } finally {
                if (loadJob === coroutineContext[Job]) {
                    isLoading = false
                }
            }
        }
    }

    private fun loadNextPage() {
        if (isLoading || !hasMore) return
        isLoading = true
        loadJob = searchScope.launch {
            try {
                val more = store.doneListItems(sort, PAGE_SIZE, loadedCount)
                adapter.append(more)
                loadedCount += more.size
                hasMore = more.size == PAGE_SIZE
            } finally {
                if (loadJob === coroutineContext[Job]) {
                    isLoading = false
                }
            }
        }
    }

    private fun performSearch(query: String, debounce: Boolean = true) {
        loadJob?.cancel()
        searchJob?.cancel()
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) {
            emptyView.text = "Пока нет завершённых задач"
            reload()
            return
        }
        emptyView.text = "Ничего не найдено"
        searchJob = searchScope.launch {
            if (debounce) delay(180)
            val results = store.searchListItems(cleanQuery, Folder.DONE)
            adapter.set(results, cleanQuery)
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (::searchHeader.isInitialized && searchHeader.closeSearch()) return
        super.onBackPressed()
    }

    override fun onDestroy() {
        super.onDestroy()
        searchScope.cancel()
    }

    private fun showSortMenu(anchor: View) {
        showPaperMenu(
            anchor,
            sorts.mapIndexed { i, s ->
                PaperMenuItem("По $s") {
                    sort = i
                    reload()
                }
            },
            alignRight = false
        )
    }

    private fun confirmClear() {
        PaperModal.confirm(
            ctx = this,
            title = "Очистить завершённые?",
            message = "Все завершённые задачи будут перемещены в корзину."
        ) {
            searchScope.launch {
                withContext(Dispatchers.IO) { store.trashAllDone() }
                reload()
            }
        }
    }
}
