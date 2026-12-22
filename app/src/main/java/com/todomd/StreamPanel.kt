package com.todomd

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Editable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.StyleSpan
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.max

/** Загрузка уменьшенной копии изображения (общая для превью вложений и ленты). */
fun decodeSampledBitmap(file: File, reqWidth: Int, reqHeight: Int): Bitmap? = runCatching {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, opts)
    var sample = 1
    while (opts.outHeight / (sample * 2) >= reqHeight && opts.outWidth / (sample * 2) >= reqWidth) sample *= 2
    BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
}.getOrNull()

/** Открыть файл приложения во внешней программе (через FileProvider). */
fun Context.openFileExternally(file: File, mime: String) {
    runCatching {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val type = mime.ifBlank { contentResolver.getType(uri) ?: "*/*" }
        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { paperToast("Нет приложения для открытия файла") }
}

/** Скругление содержимого View по контуру. */
fun View.clipRound(radiusPx: Float) {
    clipToOutline = true
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }
}

/** Волна голосового сообщения с подсветкой прослушанной части. */
class WaveView(ctx: Context) : View(ctx) {
    var levels: List<Float> = emptyList()
        set(value) { field = value; invalidate() }
    var progress: Float = 0f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val barW = ctx.dp(3).toFloat()
    private val gap = ctx.dp(3).toFloat()

    override fun onDraw(canvas: Canvas) {
        val count = max(1, ((width + gap) / (barW + gap)).toInt())
        val src = levels.ifEmpty { List(count) { 0.3f } }
        val h = height.toFloat()
        for (i in 0 until count) {
            val lv = src[(i * src.size / count).coerceIn(0, src.size - 1)].coerceIn(0.12f, 1f)
            val bh = h * lv
            val x = i * (barW + gap)
            rect.set(x, (h - bh) / 2f, x + barW, (h + bh) / 2f)
            paint.color = if (i.toFloat() / count < progress) Pal.LINK_BLUE else Pal.SEG_TEXT
            canvas.drawRoundRect(rect, barW / 2, barW / 2, paint)
        }
    }
}

/**
 * «Поток задачи»: лента сообщений (текст, файл, фото, голос) и нижняя панель ввода
 * со скрепкой, полем «Сообщение в поток...» и кнопкой микрофона/отправки.
 * Используется и на экране задачи, и в потоке подзадачи.
 */
class StreamPanel(
    private val act: Activity,
    private val scope: CoroutineScope,
    private val msgs: MutableList<StreamMsg>,
    /** Сохранить ленту после изменения. */
    private val onChanged: () -> Unit,
    /** Сообщение удалено (хост убирает вложение из задачи). */
    private val onDeleted: (StreamMsg) -> Unit,
    /** Нажата скрепка. */
    private val onAttach: () -> Unit,
    /** Прокрутить экран к концу ленты. */
    private val onScrollToEnd: () -> Unit
) {
    companion object {
        const val REQ_AUDIO = 503
        private val thumbCache = object : LruCache<String, Bitmap>(
            ((Runtime.getRuntime().maxMemory() / 1024L).toInt() / 16).coerceIn(2048, 12288)
        ) {
            override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
        }
        private val BOLD = Regex("""\*\*(.+?)\*\*""")
        private val timeFmt = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
    }

    private val store = Store.get(act)
    private val maxBubbleW = (act.resources.displayMetrics.widthPixels * 0.84f).toInt()
    val feed = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    val inputBar: LinearLayout
    private val input: EditText
    private val recordRow: LinearLayout
    private val recordTime: TextView
    private val actionBtn: FrameLayout
    private val actionIcon: ImageView
    private var filter = ""

    // Запись
    private var recorder: MediaRecorder? = null
    private var recordFile: File? = null
    private var recordStart = 0L
    private val recordLevels = mutableListOf<Float>()
    private val handler = Handler(Looper.getMainLooper())
    private val recordTick = object : Runnable {
        override fun run() {
            val r = recorder ?: return
            recordLevels.add((runCatching { r.maxAmplitude }.getOrDefault(0) / 32767f).coerceIn(0f, 1f))
            recordTime.text = duration(System.currentTimeMillis() - recordStart)
            handler.postDelayed(this, 100)
        }
    }

    // Воспроизведение
    private var player: MediaPlayer? = null
    private var playingId: String? = null
    private var playingWave: WaveView? = null
    private var playingIcon: ImageView? = null
    private var playingLabel: TextView? = null
    private var playingTotal = 0L
    private val playTick = object : Runnable {
        override fun run() {
            val p = player ?: return
            val pos = runCatching { p.currentPosition }.getOrDefault(0)
            val total = runCatching { p.duration }.getOrDefault(1).coerceAtLeast(1)
            playingWave?.progress = pos.toFloat() / total
            playingLabel?.text = duration(pos.toLong())
            handler.postDelayed(this, 50)
        }
    }

    init {
        inputBar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Pal.BG)
            setPadding(act.dp(12), act.dp(8), act.dp(12), act.dp(10))
        }
        val pill = FrameLayout(act).apply { background = act.roundBg(Pal.TASK_CARD, 26) }
        val typeRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        typeRow.addView(act.icon(R.drawable.ic_attach, Pal.SEG_TEXT, box = 46, pad = 12) { onAttach() })
        input = EditText(act).apply {
            hint = "Сообщение в поток..."
            setTextColor(Pal.TEXT)
            setHintTextColor(Pal.DIM)
            textSize = 16f
            background = null
            maxLines = 5
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setPadding(act.dp(2), act.dp(10), act.dp(14), act.dp(10))
        }
        typeRow.addView(input, LinearLayout.LayoutParams(0, WRAP, 1f))
        pill.addView(typeRow, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_VERTICAL))

        recordTime = act.label("0:00", 16f, Pal.TEXT, bold = true)
        recordRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(act.dp(16), 0, act.dp(6), 0)
            visibility = View.GONE
            addView(View(act).apply { background = act.circleBg(Pal.RED) },
                LinearLayout.LayoutParams(act.dp(10), act.dp(10)).apply { marginEnd = act.dp(10) })
            addView(recordTime)
            addView(act.label("  Запись…", 15f, Pal.DIM), LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(act.label("Отмена", 15f, Pal.LINK_BLUE, bold = true).apply {
                setPadding(act.dp(10), act.dp(10), act.dp(10), act.dp(10))
                background = act.ripple()
                isClickable = true
                setOnClickListener { stopRecording(send = false) }
            })
        }
        pill.addView(recordRow, FrameLayout.LayoutParams(MATCH, MATCH))
        inputBar.addView(pill, LinearLayout.LayoutParams(0, WRAP, 1f))
        pill.minimumHeight = act.dp(52)

        actionIcon = ImageView(act).apply {
            setImageResource(R.drawable.ic_mic)
            setColorFilter(Color.WHITE)
        }
        actionBtn = FrameLayout(act).apply {
            background = act.circleBg(Pal.BLUE_BTN)
            foreground = act.ripple()
            isClickable = true
            isFocusable = true
            addView(actionIcon, FrameLayout.LayoutParams(act.dp(24), act.dp(24), Gravity.CENTER))
            setOnClickListener { onAction() }
        }
        inputBar.addView(actionBtn, LinearLayout.LayoutParams(act.dp(52), act.dp(52)).apply { marginStart = act.dp(10) })

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = paintAction()
        })
    }

    /** Текст из поля (используется как подпись к фото) и очистка поля. */
    fun takeCaption(): String = input.text.toString().trim().also { if (it.isNotEmpty()) input.text.clear() }

    private fun paintAction() {
        val recording = recorder != null
        val hasText = input.text.isNotBlank()
        actionIcon.setImageResource(if (recording || hasText) R.drawable.ic_arrow_up else R.drawable.ic_mic)
        actionBtn.background = act.circleBg(if (recording) Pal.RED else Pal.BLUE_BTN)
    }

    private fun onAction() {
        when {
            recorder != null -> stopRecording(send = true)
            input.text.isNotBlank() -> {
                add(StreamMsg(kind = StreamKind.TEXT, text = input.text.toString().trim()))
                input.text.clear()
            }
            else -> startRecordingChecked()
        }
    }

    fun add(msg: StreamMsg) {
        msgs.add(msg)
        onChanged()
        render()
        onScrollToEnd()
    }

    fun setFilter(q: String) {
        filter = q.trim()
        render()
    }

    // ---------- Голос ----------

    private fun startRecordingChecked() {
        if (act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            act.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO)
            return
        }
        startRecording()
    }

    /** Хост передает сюда результат запроса разрешения [REQ_AUDIO]. */
    fun onAudioPermission(granted: Boolean) {
        if (granted) startRecording() else act.paperToast("Разрешите доступ к микрофону для голосовых сообщений")
    }

    private fun startRecording() {
        stopPlayback()
        val f = store.newAttachmentFile("voice", "m4a")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(act)
        else @Suppress("DEPRECATION") MediaRecorder()
        val ok = runCatching {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(64_000)
            r.setAudioSamplingRate(44_100)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
        }.isSuccess
        if (!ok) {
            runCatching { r.release() }
            f.delete()
            act.paperToast("Не удалось начать запись")
            return
        }
        recorder = r
        recordFile = f
        recordStart = System.currentTimeMillis()
        recordLevels.clear()
        act.hideKeyboard(input)
        recordRow.visibility = View.VISIBLE
        (input.parent as View).visibility = View.INVISIBLE
        recordTime.text = "0:00"
        paintAction()
        handler.post(recordTick)
    }

    private fun stopRecording(send: Boolean) {
        val r = recorder ?: return
        handler.removeCallbacks(recordTick)
        val stopped = runCatching { r.stop() }.isSuccess
        runCatching { r.release() }
        recorder = null
        recordRow.visibility = View.GONE
        (input.parent as View).visibility = View.VISIBLE
        paintAction()
        val f = recordFile ?: return
        recordFile = null
        val dur = System.currentTimeMillis() - recordStart
        if (!send || !stopped || dur < 600) {
            f.delete()
            if (send && dur < 600) act.paperToast("Слишком короткая запись")
            return
        }
        add(StreamMsg(
            kind = StreamKind.VOICE, path = f.absolutePath, name = f.name, mime = "audio/mp4",
            sizeBytes = f.length(), durationMs = dur, levels = downsample(recordLevels, 40)
        ))
    }

    private fun downsample(src: List<Float>, n: Int): List<Float> {
        if (src.isEmpty()) return emptyList()
        val peak = src.maxOrNull()?.coerceAtLeast(0.05f) ?: 1f
        return List(n) { i ->
            val from = i * src.size / n
            val to = ((i + 1) * src.size / n).coerceAtLeast(from + 1).coerceAtMost(src.size)
            (src.subList(from, to).maxOrNull() ?: 0f) / peak
        }
    }

    private fun togglePlay(m: StreamMsg, wave: WaveView, icon: ImageView, label: TextView) {
        if (playingId == m.id) {
            val p = player ?: return
            if (p.isPlaying) {
                p.pause()
                handler.removeCallbacks(playTick)
                icon.setImageResource(R.drawable.ic_play)
            } else {
                p.start()
                handler.post(playTick)
                icon.setImageResource(R.drawable.ic_pause)
            }
            return
        }
        stopPlayback()
        val file = store.resolveAttachmentFile(m.path) ?: run { act.paperToast("Файл записи не найден"); return }
        val p = MediaPlayer()
        val ok = runCatching {
            p.setDataSource(file.absolutePath)
            p.prepare()
            p.start()
        }.isSuccess
        if (!ok) {
            p.release()
            act.paperToast("Не удалось воспроизвести запись")
            return
        }
        player = p
        playingId = m.id
        playingWave = wave
        playingIcon = icon
        playingLabel = label
        playingTotal = m.durationMs
        icon.setImageResource(R.drawable.ic_pause)
        p.setOnCompletionListener { stopPlayback() }
        handler.post(playTick)
    }

    private fun stopPlayback() {
        handler.removeCallbacks(playTick)
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        playingWave?.progress = 0f
        playingIcon?.setImageResource(R.drawable.ic_play)
        playingLabel?.text = duration(playingTotal)
        playingId = null
        playingWave = null
        playingIcon = null
        playingLabel = null
    }

    /** Освободить плеер и рекордер (onPause/onDestroy хоста). */
    fun release() {
        stopRecording(send = false)
        stopPlayback()
    }

    // ---------- Лента ----------

    fun render() {
        stopPlayback()
        feed.removeAllViews()
        val q = filter.lowercase()
        val visible = if (q.isEmpty()) msgs else msgs.filter {
            it.text.lowercase().contains(q) || it.name.lowercase().contains(q)
        }
        if (visible.isEmpty() && q.isNotEmpty()) {
            feed.addView(act.label("Ничего не найдено", 14.5f, Pal.DIM).apply {
                gravity = Gravity.CENTER
                setPadding(0, act.dp(24), 0, act.dp(24))
            }, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        for (m in visible) {
            val bubble = when (m.kind) {
                StreamKind.TEXT -> textBubble(m)
                StreamKind.FILE -> fileBubble(m)
                StreamKind.IMAGE -> imageBubble(m)
                StreamKind.VOICE -> voiceBubble(m)
            }
            bubble.setOnLongClickListener { showMsgMenu(it, m); true }
            val wrap = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.START
                setPadding(0, 0, 0, act.dp(10))
            }
            bubble.minimumWidth = act.dp(120)
            wrap.addView(bubble, LinearLayout.LayoutParams(WRAP, WRAP))
            feed.addView(wrap, LinearLayout.LayoutParams(MATCH, WRAP))
        }
    }

    private fun bubbleBase(): LinearLayout = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        background = act.roundBg(Pal.TASK_CARD, 18)
        foreground = act.ripple()
        isClickable = true
        isLongClickable = true
        setPadding(act.dp(14), act.dp(11), act.dp(14), act.dp(8))
    }

    private fun timeLabel(m: StreamMsg): TextView {
        val t = LocalDateTime.ofInstant(Instant.ofEpochMilli(m.time), ZoneId.systemDefault())
        val text = if (t.toLocalDate() == LocalDate.now()) timeFmt.format(t) else Fmt.dateTime(t)
        return act.label(text, 12f, Pal.DIM).apply { gravity = Gravity.END }
    }

    private fun styled(text: String): CharSequence {
        if (!text.contains("**")) return text
        val sb = SpannableStringBuilder()
        var last = 0
        for (mt in BOLD.findAll(text)) {
            sb.append(text, last, mt.range.first)
            val start = sb.length
            sb.append(mt.groupValues[1])
            sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            last = mt.range.last + 1
        }
        sb.append(text, last, text.length)
        return sb
    }

    private fun textBubble(m: StreamMsg): View = bubbleBase().apply {
        addView(act.label(styled(m.text), 16f, Pal.TEXT).apply {
            setLineSpacing(0f, 1.2f)
            maxWidth = maxBubbleW - act.dp(28)
        })
        addView(timeLabel(m), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = act.dp(4) })
    }

    private fun fileIcon(m: StreamMsg, sizeDp: Int): View {
        val box = FrameLayout(act).apply { background = act.roundBg(Pal.TAG_BG, 10) }
        val ext = m.name.substringAfterLast('.', "").lowercase()
        val res = when {
            ext == "apk" -> R.drawable.ic_download
            else -> R.drawable.ic_doc
        }
        box.addView(ImageView(act).apply {
            setImageResource(res)
            setColorFilter(Pal.SEG_TEXT)
        }, FrameLayout.LayoutParams(act.dp(sizeDp / 2), act.dp(sizeDp / 2), Gravity.CENTER))
        if (ext == "pdf") {
            box.removeAllViews()
            box.addView(act.label("PDF", 10f, Pal.SEG_TEXT, bold = true), FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        }
        return box
    }

    private fun fileBubble(m: StreamMsg): View = bubbleBase().apply {
        setOnClickListener { openMsgFile(m) }
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(fileIcon(m, 44), LinearLayout.LayoutParams(act.dp(44), act.dp(44)))
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        col.addView(act.label(m.name, 16f, Pal.TEXT, bold = true).apply {
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.MIDDLE
            maxWidth = maxBubbleW - act.dp(140)
        })
        col.addView(act.label(if (m.sizeBytes > 0) Fmt.fileSize(m.sizeBytes) else "Файл", 13f, Pal.DIM),
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = act.dp(2) })
        row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = act.dp(12); marginEnd = act.dp(8) })
        val side = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        side.addView(act.icon(R.drawable.ic_download, Pal.SEG_TEXT, box = 34, pad = 6) { saveToDownloads(m) })
        side.addView(timeLabel(m))
        row.addView(side)
        addView(row, LinearLayout.LayoutParams(WRAP, WRAP))
        setPadding(act.dp(10), act.dp(10), act.dp(12), act.dp(8))
    }

    private fun imageBubble(m: StreamMsg): View = bubbleBase().apply {
        setPadding(act.dp(8), act.dp(8), act.dp(12), act.dp(8))
        setOnClickListener { openMsgFile(m) }
        val w = act.dp(208)
        val img = ImageView(act).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = act.roundBg(Pal.TAG_BG, 14)
            clipRound(act.dp(14).toFloat())
        }
        addView(img, LinearLayout.LayoutParams(w, act.dp(220)))
        val key = "${m.path}|$w"
        val cached = thumbCache.get(key)
        if (cached != null) {
            img.setImageBitmap(cached)
            img.layoutParams.height = (w * cached.height / cached.width.coerceAtLeast(1)).coerceIn(act.dp(120), act.dp(300))
        } else {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    store.resolveAttachmentFile(m.path)?.let { decodeSampledBitmap(it, w, w) }?.also { thumbCache.put(key, it) }
                }
                if (bmp != null) {
                    img.setImageBitmap(bmp)
                    img.layoutParams.height = (w * bmp.height / bmp.width.coerceAtLeast(1)).coerceIn(act.dp(120), act.dp(300))
                    img.requestLayout()
                }
            }
        }
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(act.dp(6), act.dp(8), 0, 0)
        }
        row.addView(act.label(m.text, 15.5f, Pal.TEXT), LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(timeLabel(m))
        addView(row, LinearLayout.LayoutParams(w, WRAP))
    }

    private fun voiceBubble(m: StreamMsg): View = bubbleBase().apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(act.dp(10), act.dp(10), act.dp(14), act.dp(10))
        val playIcon = ImageView(act).apply {
            setImageResource(R.drawable.ic_play)
            setColorFilter(Pal.BG)
        }
        val playBtn = FrameLayout(act).apply {
            background = act.circleBg(Pal.TEXT)
            addView(playIcon, FrameLayout.LayoutParams(act.dp(20), act.dp(20), Gravity.CENTER))
        }
        val wave = WaveView(act).apply { levels = m.levels }
        val dur = act.label(duration(m.durationMs), 16f, Pal.TEXT).apply { gravity = Gravity.END }
        addView(playBtn, LinearLayout.LayoutParams(act.dp(40), act.dp(40)))
        addView(wave, LinearLayout.LayoutParams(act.dp(140), act.dp(30)).apply { marginStart = act.dp(12); marginEnd = act.dp(12) })
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            addView(dur)
            addView(timeLabel(m), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = act.dp(4) })
        })
        playBtn.setOnClickListener { togglePlay(m, wave, playIcon, dur) }
        setOnClickListener { togglePlay(m, wave, playIcon, dur) }
    }

    private fun duration(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }

    private fun openMsgFile(m: StreamMsg) {
        val f = store.resolveAttachmentFile(m.path) ?: run { act.paperToast("Файл не найден на устройстве"); return }
        act.openFileExternally(f, m.mime)
    }

    /** Кнопка загрузки: копия файла в «Загрузки». */
    private fun saveToDownloads(m: StreamMsg) {
        val f = store.resolveAttachmentFile(m.path) ?: run { act.paperToast("Файл не найден на устройстве"); return }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            act.openFileExternally(f, m.mime)
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val cr = act.contentResolver
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, m.name)
                        if (m.mime.isNotBlank()) put(MediaStore.Downloads.MIME_TYPE, m.mime)
                    }
                    val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
                    cr.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } }
                    true
                }.getOrDefault(false)
            }
            act.paperToast(if (ok) "Сохранено в «Загрузки»: ${m.name}" else "Не удалось сохранить файл")
        }
    }

    private fun showMsgMenu(anchor: View, m: StreamMsg) {
        val items = mutableListOf<PaperMenuItem>()
        if (m.text.isNotBlank()) items += PaperMenuItem("Копировать текст", R.drawable.ic_doc) {
            (act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("text", m.text))
            act.paperToast("Скопировано")
        }
        if (m.kind == StreamKind.FILE || m.kind == StreamKind.IMAGE) {
            items += PaperMenuItem("Открыть", R.drawable.ic_attach) { openMsgFile(m) }
            items += PaperMenuItem("Сохранить в загрузки", R.drawable.ic_download, isDividerAfter = true) { saveToDownloads(m) }
        }
        items += PaperMenuItem("Удалить", R.drawable.ic_delete) {
            PaperModal.confirm(act, "Удалить сообщение?", "Сообщение будет удалено из потока.", confirmText = "Удалить") {
                stopPlayback()
                msgs.removeAll { it.id == m.id }
                onDeleted(m)
                onChanged()
                render()
            }
        }
        act.showPaperMenu(anchor, items, alignRight = false)
    }
}

/** Разделитель «— ПОТОК ЗАДАЧИ —» с линиями по бокам. */
fun Context.streamDivider(text: String): View = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    val line = { View(context).apply { setBackgroundColor(Pal.DIVIDER) } }
    addView(line(), LinearLayout.LayoutParams(0, dp(1), 1f))
    addView(label(text, 12f, Pal.SEG_TEXT, bold = true).apply {
        letterSpacing = 0.04f
        background = roundBg(Pal.TASK_CARD, 14)
        setPadding(dp(14), dp(6), dp(14), dp(6))
    }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(8); marginEnd = dp(8) })
    addView(line(), LinearLayout.LayoutParams(0, dp(1), 1f))
}
