package com.todomd

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.ContentUris
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.TextUtils
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Выбор вложения: нижняя панель с вкладками «Галерея» (сетка фото 3 колонки, камера,
 * мультивыбор) и «Файл» (внутреннее хранилище, папка приложения, недавние файлы).
 */
class AttachPicker(
    private val act: Activity,
    private val scope: CoroutineScope,
    /** Выбранные фото/файлы. */
    private val onUris: (List<Uri>) -> Unit,
    /** Ячейка камеры. */
    private val onCamera: () -> Unit,
    /** Системный выбор файла; параметр — MIME-тип (все файлы или только изображения). */
    private val onSystemPicker: (String) -> Unit
) {
    companion object {
        const val REQ_MEDIA = 504
        private val thumbs = object : LruCache<String, Bitmap>(
            ((Runtime.getRuntime().maxMemory() / 1024L).toInt() / 12).coerceIn(4096, 16384)
        ) {
            override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    private class Recent(val uri: Uri, val name: String, val size: Long, val mime: String)

    private var dialog: Dialog? = null
    private val selected = LinkedHashSet<Uri>()
    private val images = mutableListOf<Uri>()
    private lateinit var galleryBox: FrameLayout
    private lateinit var grid: RecyclerView
    private lateinit var permBox: LinearLayout
    private lateinit var filesScroll: ScrollView
    private lateinit var recentCard: LinearLayout
    private lateinit var attachBtn: TextView
    private lateinit var tabGallery: LinearLayout
    private lateinit var tabFile: LinearLayout
    private var showAppFolder = false

    fun show() {
        selected.clear()
        val content = FrameLayout(act)

        // --- Галерея ---
        galleryBox = FrameLayout(act)
        grid = RecyclerView(act).apply {
            layoutManager = GridLayoutManager(act, 3)
            clipToPadding = false
            setPadding(0, 0, 0, act.dp(96))
            adapter = GridAdapter()
        }
        galleryBox.addView(grid, FrameLayout.LayoutParams(MATCH, MATCH))
        permBox = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(act.dp(24), act.dp(150), act.dp(24), 0)
            visibility = View.GONE
            addView(act.label("Нет доступа к фото", 16f, Pal.TEXT, bold = true))
            addView(act.label("Разрешите доступ, чтобы выбирать снимки прямо здесь.", 14f, Pal.DIM).apply {
                gravity = Gravity.CENTER
                setPadding(0, act.dp(6), 0, act.dp(14))
            })
            addView(act.label("Разрешить доступ", 15f, Color.WHITE, bold = true).apply {
                background = act.roundBg(Pal.BLUE_BTN, 20)
                setPadding(act.dp(20), act.dp(10), act.dp(20), act.dp(10))
                isClickable = true
                setOnClickListener { requestMedia() }
            })
            addView(act.label("Открыть системную галерею", 14.5f, Pal.LINK_BLUE).apply {
                setPadding(act.dp(12), act.dp(14), act.dp(12), act.dp(8))
                isClickable = true
                setOnClickListener { dismiss(); onSystemPicker("image/*") }
            })
        }
        galleryBox.addView(permBox, FrameLayout.LayoutParams(MATCH, WRAP))
        content.addView(galleryBox, FrameLayout.LayoutParams(MATCH, MATCH))

        // --- Файл ---
        filesScroll = ScrollView(act).apply {
            visibility = View.GONE
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val filesCol = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(act.dp(14), act.dp(4), act.dp(14), act.dp(100))
        }
        val sources = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = act.roundBg(Pal.TASK_CARD, 20)
            setPadding(0, act.dp(6), 0, act.dp(6))
        }
        sources.addView(sourceRow(R.drawable.ic_storage, Pal.FOLDER_GREEN, "Внутреннее хранилище", "Поиск в файловой системе") {
            dismiss(); onSystemPicker("*/*")
        })
        sources.addView(sourceRow(R.drawable.ic_folder, Pal.FOLDER_PRESETS[0], "SavedDo", "Поиск в папке приложения") {
            showAppFolder = !showAppFolder
            loadRecent()
        })
        filesCol.addView(sources, LinearLayout.LayoutParams(MATCH, WRAP))
        recentCard = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = act.roundBg(Pal.TASK_CARD, 20)
            setPadding(0, act.dp(12), 0, act.dp(8))
        }
        filesCol.addView(recentCard, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = act.dp(12) })
        filesScroll.addView(filesCol)
        content.addView(filesScroll, FrameLayout.LayoutParams(MATCH, MATCH))

        // --- Нижняя плавающая панель: «Прикрепить (N)» + вкладки ---
        val bottom = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, act.dp(12))
        }
        attachBtn = act.label("", 15f, Color.WHITE, bold = true).apply {
            background = act.roundBg(Pal.BLUE_BTN, 22)
            setPadding(act.dp(22), act.dp(10), act.dp(22), act.dp(10))
            elevation = act.dp(4).toFloat()
            visibility = View.GONE
            isClickable = true
            setOnClickListener {
                val list = selected.toList()
                dismiss()
                onUris(list)
            }
        }
        bottom.addView(attachBtn, LinearLayout.LayoutParams(WRAP, WRAP).apply {
            bottomMargin = act.dp(10)
            gravity = Gravity.CENTER_HORIZONTAL
        })
        val tabs = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            background = act.roundBg(Pal.CARD, 24)
            elevation = act.dp(6).toFloat()
            setPadding(act.dp(6), act.dp(6), act.dp(6), act.dp(6))
        }
        tabGallery = tab(R.drawable.ic_photo, "Галерея") { switchTab(gallery = true) }
        tabFile = tab(R.drawable.ic_doc, "Файл") { switchTab(gallery = false) }
        tabs.addView(tabGallery, LinearLayout.LayoutParams(act.dp(92), WRAP))
        tabs.addView(tabFile, LinearLayout.LayoutParams(act.dp(92), WRAP))
        bottom.addView(tabs, LinearLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL })
        content.addView(bottom, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))

        dialog = PaperModal.bottomPanel(act, content, heightFraction = 0.7f, centered = true)
        switchTab(gallery = true)
    }

    fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }

    /** Хост передает сюда результат запроса [REQ_MEDIA]. */
    fun onMediaPermission() {
        if (dialog?.isShowing == true) {
            loadGallery()
            loadRecent()
        }
    }

    private fun hasMediaAccess(): Boolean = when {
        Build.VERSION.SDK_INT >= 34 ->
            granted(Manifest.permission.READ_MEDIA_IMAGES) || granted("android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> granted(Manifest.permission.READ_MEDIA_IMAGES)
        else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun granted(p: String) = act.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun requestMedia() {
        val perms = when {
            Build.VERSION.SDK_INT >= 34 ->
                arrayOf(Manifest.permission.READ_MEDIA_IMAGES, "android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        act.requestPermissions(perms, REQ_MEDIA)
    }

    private fun switchTab(gallery: Boolean) {
        galleryBox.visibility = if (gallery) View.VISIBLE else View.GONE
        filesScroll.visibility = if (gallery) View.GONE else View.VISIBLE
        paintTab(tabGallery, gallery)
        paintTab(tabFile, !gallery)
        updateAttachBtn()
        if (gallery) loadGallery() else loadRecent()
    }

    private fun tab(iconRes: Int, title: String, onClick: () -> Unit) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(0, act.dp(6), 0, act.dp(6))
        isClickable = true
        setOnClickListener { onClick() }
        addView(ImageView(act).apply { setImageResource(iconRes) }, LinearLayout.LayoutParams(act.dp(24), act.dp(24)))
        addView(act.label(title, 12.5f, Pal.SEG_TEXT), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = act.dp(3) })
    }

    private fun paintTab(t: LinearLayout, active: Boolean) {
        val c = if (active) Pal.LINK_BLUE else Pal.SEG_TEXT
        (t.getChildAt(0) as ImageView).setColorFilter(c)
        (t.getChildAt(1) as TextView).setTextColor(c)
        t.background = if (active) act.roundBg(Pal.SEG_ACTIVE_BG, 18) else null
    }

    private fun updateAttachBtn() {
        val n = selected.size
        attachBtn.visibility = if (n > 0 && galleryBox.visibility == View.VISIBLE) View.VISIBLE else View.GONE
        attachBtn.text = "Прикрепить ($n)"
    }

    // ---------- Галерея ----------

    private fun loadGallery() {
        if (!hasMediaAccess()) {
            permBox.visibility = View.VISIBLE
            images.clear()
            grid.adapter?.notifyDataSetChanged()
            return
        }
        permBox.visibility = View.GONE
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                val out = mutableListOf<Uri>()
                runCatching {
                    act.contentResolver.query(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        arrayOf(MediaStore.Images.Media._ID), null, null,
                        "${MediaStore.Images.Media.DATE_ADDED} DESC"
                    )?.use { c ->
                        val idCol = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                        while (c.moveToNext() && out.size < 300) {
                            out.add(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(idCol)))
                        }
                    }
                }
                out
            }
            images.clear()
            images.addAll(list)
            grid.adapter?.notifyDataSetChanged()
        }
    }

    private fun loadThumb(uri: Uri, px: Int): Bitmap? {
        val key = "$uri|$px"
        thumbs.get(key)?.let { return it }
        val bmp = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                act.contentResolver.loadThumbnail(uri, Size(px, px), null)
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Thumbnails.getThumbnail(
                    act.contentResolver, ContentUris.parseId(uri), MediaStore.Images.Thumbnails.MINI_KIND, null
                )
            }
        }.getOrNull()
        if (bmp != null) thumbs.put(key, bmp)
        return bmp
    }

    private inner class GridAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private val cell = (act.resources.displayMetrics.widthPixels - act.dp(32)) / 3

        inner class VH(val box: FrameLayout, val img: ImageView, val check: FrameLayout, val glyph: ImageView) :
            RecyclerView.ViewHolder(box) {
            var uri: Uri? = null
        }

        override fun getItemCount(): Int = images.size + 1
        override fun getItemViewType(position: Int): Int = if (position == 0) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val box = FrameLayout(act).apply {
                layoutParams = RecyclerView.LayoutParams(MATCH, cell)
                setPadding(1, 1, 1, 1)
            }
            if (viewType == 0) {
                box.setBackgroundColor(Pal.BG)
                box.addView(ImageView(act).apply {
                    setImageResource(R.drawable.ic_camera)
                    setColorFilter(Color.WHITE)
                }, FrameLayout.LayoutParams(act.dp(28), act.dp(28), Gravity.TOP or Gravity.END).apply {
                    setMargins(0, act.dp(12), act.dp(12), 0)
                })
                box.isClickable = true
                box.setOnClickListener { dismiss(); onCamera() }
                return object : RecyclerView.ViewHolder(box) {}
            }
            val img = ImageView(act).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(Pal.TASK_CARD)
            }
            box.addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
            val glyph = ImageView(act).apply {
                setImageResource(R.drawable.ic_check_bold)
                setColorFilter(Color.WHITE)
            }
            val check = FrameLayout(act).apply { addView(glyph, FrameLayout.LayoutParams(act.dp(13), act.dp(13), Gravity.CENTER)) }
            box.addView(check, FrameLayout.LayoutParams(act.dp(24), act.dp(24), Gravity.TOP or Gravity.END).apply {
                setMargins(0, act.dp(8), act.dp(8), 0)
            })
            val vh = VH(box, img, check, glyph)
            box.isClickable = true
            box.setOnClickListener {
                val u = vh.uri ?: return@setOnClickListener
                if (!selected.remove(u)) selected.add(u)
                paintCheck(vh)
                updateAttachBtn()
            }
            return vh
        }

        private fun paintCheck(vh: VH) {
            val on = vh.uri in selected
            vh.check.background = if (on) act.circleBg(Pal.BLUE_BTN)
            else act.ringCircleBg(Color.WHITE, 1.6f, Color.argb(60, 0, 0, 0))
            vh.glyph.visibility = if (on) View.VISIBLE else View.GONE
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val vh = holder as? VH ?: return
            val u = images[position - 1]
            vh.uri = u
            paintCheck(vh)
            vh.img.setImageBitmap(null)
            val key = "$u|$cell"
            val cached = thumbs.get(key)
            if (cached != null) {
                vh.img.setImageBitmap(cached)
                return
            }
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { loadThumb(u, cell) }
                if (vh.uri == u && bmp != null) vh.img.setImageBitmap(bmp)
            }
        }
    }

    // ---------- Файл ----------

    private fun sourceRow(iconRes: Int, color: Int, title: String, sub: String, onClick: () -> Unit) =
        LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(act.dp(16), act.dp(10), act.dp(16), act.dp(10))
            background = act.ripple()
            isClickable = true
            setOnClickListener { onClick() }
            addView(FrameLayout(act).apply {
                background = act.circleBg(color)
                addView(ImageView(act).apply {
                    setImageResource(iconRes)
                    setColorFilter(Color.WHITE)
                }, FrameLayout.LayoutParams(act.dp(22), act.dp(22), Gravity.CENTER))
            }, LinearLayout.LayoutParams(act.dp(44), act.dp(44)))
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                addView(act.label(title, 16.5f, Pal.TEXT, bold = true))
                addView(act.label(sub, 13.5f, Pal.DIM), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = act.dp(2) })
            }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = act.dp(14) })
        }

    private fun loadRecent() {
        scope.launch {
            val list = withContext(Dispatchers.IO) { if (showAppFolder) appFolderFiles() else recentFiles() }
            recentCard.removeAllViews()
            recentCard.addView(act.label(if (showAppFolder) "SavedDo" else "Недавние файлы", 15f, Pal.LINK_BLUE, bold = true).apply {
                setPadding(act.dp(16), 0, act.dp(16), act.dp(6))
            })
            if (list.isEmpty()) {
                recentCard.addView(act.label(
                    if (showAppFolder) "В папке приложения пока нет файлов"
                    else if (hasMediaAccess()) "Нет недавних файлов" else "Разрешите доступ к файлам, чтобы видеть недавние",
                    14f, Pal.DIM
                ).apply {
                    setPadding(act.dp(16), act.dp(8), act.dp(16), act.dp(10))
                    if (!showAppFolder && !hasMediaAccess()) {
                        setTextColor(Pal.LINK_BLUE)
                        isClickable = true
                        setOnClickListener { requestMedia() }
                    }
                })
            }
            for (r in list) recentCard.addView(recentRow(r))
        }
    }

    private fun recentRow(r: Recent): View = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(act.dp(16), act.dp(8), act.dp(16), act.dp(8))
        background = act.ripple()
        isClickable = true
        setOnClickListener { dismiss(); onUris(listOf(r.uri)) }
        val iconBox = FrameLayout(act).apply { background = act.roundBg(Pal.TAG_BG, 8) }
        val iv = ImageView(act).apply {
            setImageResource(R.drawable.ic_doc)
            setColorFilter(Pal.FOLDER_GREEN)
        }
        iconBox.addView(iv, FrameLayout.LayoutParams(act.dp(24), act.dp(24), Gravity.CENTER))
        if (r.mime.startsWith("image/")) {
            val thumb = ImageView(act).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipRound(act.dp(8).toFloat())
            }
            iconBox.addView(thumb, FrameLayout.LayoutParams(MATCH, MATCH))
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    if (r.uri.scheme == "file") r.uri.path?.let { decodeSampledBitmap(File(it), 96, 96) }
                    else loadThumb(r.uri, 96)
                }
                if (bmp != null) thumb.setImageBitmap(bmp)
            }
        }
        addView(iconBox, LinearLayout.LayoutParams(act.dp(40), act.dp(44)))
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(act.label(r.name, 16f, Pal.TEXT, bold = true).apply {
                setSingleLine(true)
                ellipsize = TextUtils.TruncateAt.END
            })
            addView(act.label(Fmt.fileSize(r.size), 13f, Pal.DIM), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = act.dp(2) })
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = act.dp(14) })
    }

    private fun appFolderFiles(): List<Recent> = Store.get(act).appFiles().take(50).map {
        val ext = it.extension.lowercase()
        val mime = if (ext in setOf("jpg", "jpeg", "png", "webp")) "image/$ext" else ""
        Recent(Uri.fromFile(it), it.name, it.length(), mime)
    }

    private fun recentFiles(): List<Recent> {
        if (!hasMediaAccess()) return emptyList()
        val out = mutableListOf<Recent>()
        runCatching {
            val base = MediaStore.Files.getContentUri("external")
            act.contentResolver.query(
                base,
                arrayOf(
                    MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME,
                    MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.MIME_TYPE
                ),
                "${MediaStore.Files.FileColumns.MIME_TYPE} IS NOT NULL AND ${MediaStore.Files.FileColumns.SIZE} > 0",
                null,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )?.use { c ->
                val id = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val name = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val size = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val mime = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
                while (c.moveToNext() && out.size < 30) {
                    val m = c.getString(mime).orEmpty()
                    val uri = if (m.startsWith("image/"))
                        ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(id))
                    else ContentUris.withAppendedId(base, c.getLong(id))
                    out.add(Recent(uri, c.getString(name) ?: "Файл", c.getLong(size), m))
                }
            }
        }
        return out
    }
}

/**
 * Общая логика вложений для экранов с потоком: открывает [AttachPicker], камеру и системный
 * выбор файлов, импортирует результат в папку вложений и отдает готовые сообщения потока.
 * Хост пробрасывает сюда onActivityResult / onRequestPermissionsResult.
 */
class StreamAttacher(
    private val act: Activity,
    private val scope: CoroutineScope,
    /** Подпись к первому вложению (текст из поля ввода). */
    private val caption: () -> String,
    private val onMsgs: (List<StreamMsg>) -> Unit
) {
    companion object {
        private const val REQ_FILE = 505
        private const val REQ_CAMERA = 506
    }

    private val store = Store.get(act)
    private var cameraFile: File? = null
    private val picker = AttachPicker(act, scope, ::importUris, ::openCamera, ::openSystemPicker)

    fun open() = picker.show()

    private fun openSystemPicker(mime: String) {
        val intent = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(android.content.Intent.CATEGORY_OPENABLE)
            type = mime
            putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        runCatching {
            @Suppress("DEPRECATION")
            act.startActivityForResult(intent, REQ_FILE)
        }.onFailure { act.paperToast("Не удалось открыть выбор файла") }
    }

    private fun openCamera() {
        val f = store.newAttachmentFile("photo", "jpg")
        cameraFile = f
        val uri = androidx.core.content.FileProvider.getUriForFile(act, "${act.packageName}.files", f)
        val intent = android.content.Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, uri)
            addFlags(android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            @Suppress("DEPRECATION")
            act.startActivityForResult(intent, REQ_CAMERA)
        }.onFailure {
            cameraFile = null
            f.delete()
            act.paperToast("Камера недоступна")
        }
    }

    /** true — результат обработан. */
    fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?): Boolean {
        when (requestCode) {
            REQ_FILE -> {
                if (resultCode == Activity.RESULT_OK && data != null) {
                    val uris = mutableListOf<Uri>()
                    data.clipData?.let { cd -> for (i in 0 until cd.itemCount) uris.add(cd.getItemAt(i).uri) }
                    if (uris.isEmpty()) data.data?.let { uris.add(it) }
                    importUris(uris)
                }
                return true
            }
            REQ_CAMERA -> {
                val f = cameraFile
                cameraFile = null
                if (f != null) {
                    if (resultCode == Activity.RESULT_OK && f.exists() && f.length() > 0) {
                        onMsgs(listOf(StreamMsg(
                            kind = StreamKind.IMAGE, text = caption(), path = f.absolutePath,
                            name = f.name, mime = "image/jpeg", sizeBytes = f.length()
                        )))
                    } else f.delete()
                }
                return true
            }
        }
        return false
    }

    /** true — результат обработан. */
    fun onPermissionResult(requestCode: Int): Boolean {
        if (requestCode != AttachPicker.REQ_MEDIA) return false
        picker.onMediaPermission()
        return true
    }

    private fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            val atts = withContext(Dispatchers.IO) { uris.mapNotNull { store.importAttachment(it) } }
            if (atts.size < uris.size) act.paperToast("Часть файлов недоступна или больше 25 МБ")
            if (atts.isEmpty()) return@launch
            val now = System.currentTimeMillis()
            val text = caption()
            val msgs = atts.mapIndexed { i, a -> StreamMsg.fromAttachment(a, now + i) }.toMutableList()
            if (text.isNotEmpty()) {
                // Подпись — к первому фото; для файла отдельным сообщением перед ним.
                if (msgs[0].kind == StreamKind.IMAGE) msgs[0] = msgs[0].copy(text = text)
                else msgs.add(0, StreamMsg(kind = StreamKind.TEXT, text = text, time = now - 1))
            }
            onMsgs(msgs)
        }
    }
}
