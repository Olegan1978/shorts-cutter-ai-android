package com.shortscutter.app

import android.content.ContentValues
import android.media.MediaMetadataRetriever
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.graphics.Bitmap
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.effect.GaussianBlurWithFrameOverlaid
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

@OptIn(UnstableApi::class)
class MainActivity : ComponentActivity() {
    private lateinit var videoInfo: TextView
    private lateinit var statusInfo: TextView
    private lateinit var createButton: Button
    private lateinit var smartButton: Button
    private lateinit var startTimeInput: EditText
    private lateinit var endTimeInput: EditText
    private lateinit var manualCutButton: Button
    private lateinit var previewButton: Button
    private lateinit var videoPreview: PlayerView
    private lateinit var timeline: SeekBar
    private lateinit var timelineInfo: TextView
    private val timelineTick = object : Runnable {
        override fun run() {
            val player = previewPlayer
            if (player != null && player.duration > 0 && !timeline.isPressed) {
                timeline.progress = (player.currentPosition / 1000L).toInt().coerceIn(0, timeline.max)
                timelineInfo.text = formatTime(player.currentPosition) + " / " + formatTime(videoDurationMs)
            }
            previewHandler.postDelayed(this, 250)
        }
    }
    private var previewPlayer: ExoPlayer? = null
    private val previewHandler = Handler(Looper.getMainLooper())
    private var previewStopTask: Runnable? = null
    private lateinit var durationButtons: List<Button>
    private var selectedVideo: Uri? = null
    private var videoDurationMs = 0L
    private var clipLengthSeconds = 30
    private enum class VideoFormat(val label: String, val width: Int, val height: Int) {
        VERTICAL("9:16", 1080, 1920),
        SQUARE("1:1", 1080, 1920),
        LANDSCAPE("16:9", 1920, 1080)
    }
    private var selectedFormat = VideoFormat.VERTICAL
    private enum class VideoQuality(val label: String, val shortSide: Int) {
        HD("720p", 720),
        FULL_HD("1080p", 1080)
    }
    private var selectedQuality = VideoQuality.HD
    private val proAccess = ProAccess(proActive = false)
    private lateinit var trialAccess: TrialAccess
    private lateinit var qualityButtons: List<Button>
    private lateinit var formatButtons: List<Button>
    private val worker = Executors.newSingleThreadExecutor()

    private val videoPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) { }
                selectedVideo = uri
                showVideoInfo(uri)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        trialAccess = TrialAccess(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(0xFF101522.toInt())
        }
        val title = TextView(this).apply {
            text = "🎬 SHORTS CUTTER AI"
            textSize = 26f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "Нарезка видео в вертикальный формат 9:16"
            textSize = 15f
            setTextColor(0xFFB0BEC5.toInt())
            gravity = Gravity.CENTER
        }
        val selectButton = Button(this).apply {
            text = "📁 ВЫБРАТЬ ВИДЕО"
            setOnClickListener { videoPicker.launch(arrayOf("video/*")) }
        }
        videoInfo = TextView(this).apply {
            text = "Видео ещё не выбрано"
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }
        val lengthTitle = TextView(this).apply {
            text = "ДЛИТЕЛЬНОСТЬ ОДНОГО SHORTS"
            textSize = 14f
            setTextColor(0xFF90CAF9.toInt())
            gravity = Gravity.CENTER
        }
        val formatTitle = TextView(this).apply {
            text = "ФОРМАТ ВИДЕО"
            textSize = 14f
            setTextColor(0xFF90CAF9.toInt())
            gravity = Gravity.CENTER
        }
        formatButtons = VideoFormat.values().map { format ->
            Button(this).apply {
                text = format.label
                isAllCaps = false
                setOnClickListener {
                    val feature = when (format) {
                        VideoFormat.VERTICAL -> ProAccess.Feature.FORMAT_9_16
                        VideoFormat.SQUARE -> ProAccess.Feature.FORMAT_1_1
                        VideoFormat.LANDSCAPE -> ProAccess.Feature.FORMAT_16_9
                    }
                    if (!proAccess.isAllowed(feature)) {
                        showProDialog("Формат " + format.label + " доступен в PRO")
                        return@setOnClickListener
                    }
                    selectedFormat = format
                    updateFormatButtons()
                    statusInfo.text = "Выбран формат " + format.label + " (" + format.width + "×" + format.height + ")"
                    updateCreateButtonText()
                }
            }
        }
        // Два ряда по две кнопки: все четыре формата видны и доступны на узких экранах.
        val formatRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val formatTopRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val formatBottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        formatButtons.forEachIndexed { index, button ->
            val targetRow = if (index < 2) formatTopRow else formatBottomRow
            targetRow.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        formatRow.addView(formatTopRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        formatRow.addView(formatBottomRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val qualityTitle = TextView(this).apply {
            text = "КАЧЕСТВО ВИДЕО"
            textSize = 14f
            setTextColor(0xFF90CAF9.toInt())
            gravity = Gravity.CENTER
        }
        qualityButtons = VideoQuality.values().map { quality ->
            Button(this).apply {
                text = quality.label
                isAllCaps = false
                setOnClickListener {
                    if (quality == VideoQuality.FULL_HD &&
                        !proAccess.isAllowed(ProAccess.Feature.EXPORT_1080P)) {
                        showProDialog("Качество 1080p доступно в PRO")
                        return@setOnClickListener
                    }
                    selectedQuality = quality
                    updateQualityButtons()
                    statusInfo.text = "Выбрано качество ${quality.label}"
                    updateCreateButtonText()
                }
            }
        }
        val qualityRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        qualityButtons.forEach { button ->
            qualityRow.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        durationButtons = listOf(15, 30, 45, 60).map { seconds ->
            Button(this).apply {
                text = "${seconds} сек."
                isAllCaps = false
                setOnClickListener {
                    clipLengthSeconds = seconds
                    updateDurationButtons()
                    statusInfo.text = "Выбрана длительность: $seconds сек."
                }
            }
        }
        val durationRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        durationButtons.forEach {
            durationRow.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        videoPreview = PlayerView(this).apply {
            setBackgroundColor(0xFF000000.toInt())
            useController = true
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        previewButton = Button(this).apply {
            text = "▶ ПРЕДПРОСМОТР ФРАГМЕНТА"
            isEnabled = false
            setOnClickListener { previewManualCut() }
        }
        timelineInfo = TextView(this).apply {
            text = "00:00 / 00:00"
            textSize = 13f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }
        timeline = SeekBar(this).apply {
            max = 1
            isEnabled = false
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) timelineInfo.text = formatTime(progress * 1000L) + " / " + formatTime(videoDurationMs)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    previewPlayer?.seekTo((timeline.progress * 1000L).coerceAtMost(videoDurationMs))
                }
            })
        }
        val markStartButton = Button(this).apply {
            text = "◀ НАЧАЛО"
            isAllCaps = false
            setOnClickListener {
                val seconds = ((previewPlayer?.currentPosition ?: 0L) / 1000L).toInt()
                startTimeInput.setText(seconds.toString())
                statusInfo.text = "Начало фрагмента: $seconds сек."
            }
        }
        val markEndButton = Button(this).apply {
            text = "КОНЕЦ ▶"
            isAllCaps = false
            setOnClickListener {
                val seconds = ((previewPlayer?.currentPosition ?: 0L) / 1000L).toInt()
                endTimeInput.setText(seconds.toString())
                statusInfo.text = "Конец фрагмента: $seconds сек."
            }
        }
        val markRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(markStartButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(markEndButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        val manualTitle = TextView(this).apply {
            text = "РУЧНАЯ ОБРЕЗКА (секунды)"
            textSize = 14f
            setTextColor(0xFF90CAF9.toInt())
            gravity = Gravity.CENTER
        }
        startTimeInput = EditText(this).apply {
            hint = "Начало"
            setText("0")
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFFB0BEC5.toInt())
            gravity = Gravity.CENTER
            setSingleLine(true)
        }
        endTimeInput = EditText(this).apply {
            hint = "Конец"
            setText("30")
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFFB0BEC5.toInt())
            gravity = Gravity.CENTER
            setSingleLine(true)
        }
        val manualTimeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(startTimeInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(endTimeInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        manualCutButton = Button(this).apply {
            text = "✂ ОБРЕЗАТЬ ПО МОИМ ВРЕМЕНАМ"
            isEnabled = false
            setOnClickListener { createManualCut() }
        }
        smartButton = Button(this).apply {
            text = "✨ НАЙТИ ЛУЧШИЕ МОМЕНТЫ"
            isEnabled = false
            setOnClickListener {
                if (!proAccess.isAllowed(ProAccess.Feature.SMART_MOMENTS)) {
                    showProDialog("Поиск лучших моментов доступен в PRO")
                } else {
                    findSmartMoments()
                }
            }
        }
        createButton = Button(this).apply {
            text = "✂ СОЗДАТЬ ВИДЕО " + selectedFormat.label
            isEnabled = false
            setOnClickListener { createShorts() }
        }
        statusInfo = TextView(this).apply {
            text = trialAccess.statusLabel() + "\nВыбери видео и длительность клипа"
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }
        layout.addView(title, params())
        layout.addView(subtitle, params())
        layout.addView(selectButton, params())
        layout.addView(videoInfo, params())
        layout.addView(formatTitle, params())
        layout.addView(formatRow, params())
        layout.addView(qualityTitle, params())
        layout.addView(qualityRow, params())
        layout.addView(lengthTitle, params())
        layout.addView(durationRow, params())
        layout.addView(videoPreview, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (210 * resources.displayMetrics.density).toInt()
        ).apply { setMargins(0, 10, 0, 10) })
        layout.addView(timelineInfo, params())
        layout.addView(timeline, params())
        layout.addView(markRow, params())
        layout.addView(previewButton, params())
        layout.addView(manualTitle, params())
        layout.addView(manualTimeRow, params())
        layout.addView(manualCutButton, params())
        layout.addView(smartButton, params())
        layout.addView(createButton, params())
        layout.addView(statusInfo, params())
        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            isVerticalScrollBarEnabled = true
            setPadding(0, 0, 0, (220 * resources.displayMetrics.density).toInt())
            setBackgroundColor(0xFF101522.toInt())
            addView(layout, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        listOf(startTimeInput, endTimeInput).forEach { field ->
            field.setOnFocusChangeListener { view, hasFocus ->
                if (hasFocus) scrollView.post {
                    scrollView.smoothScrollTo(0, view.bottom + (32 * resources.displayMetrics.density).toInt())
                }
            }
        }
        setContentView(scrollView)
        updateDurationButtons()
        updateFormatButtons()
        updateQualityButtons()
        updateCreateButtonText()
        previewHandler.post(timelineTick)
    }

    private fun formatTime(ms: Long): String {
        val total = (ms / 1000L).coerceAtLeast(0L)
        return String.format(java.util.Locale.US, "%02d:%02d", total / 60L, total % 60L)
    }

    private fun params(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 10, 0, 10) }

    private fun updateDurationButtons() {
        durationButtons.forEachIndexed { index, button ->
            button.alpha = if ((index + 1) * 15 == clipLengthSeconds) 1f else 0.65f
        }
    }

    private fun updateFormatButtons() {
        formatButtons.forEach { button ->
            val allowed = when (button.text) {
                VideoFormat.VERTICAL.label -> proAccess.isAllowed(ProAccess.Feature.FORMAT_9_16)
                VideoFormat.SQUARE.label -> proAccess.isAllowed(ProAccess.Feature.FORMAT_1_1)
                VideoFormat.LANDSCAPE.label -> proAccess.isAllowed(ProAccess.Feature.FORMAT_16_9)
                else -> false
            }
            button.text = button.text.toString().removeSuffix(" 🔒") + if (allowed) "" else " 🔒"
            button.alpha = if (button.text.startsWith(selectedFormat.label)) 1f else 0.6f
        }
    }

    private fun updateQualityButtons() {
        qualityButtons.forEach { button ->
            val allowed = button.text.toString().startsWith("720") ||
                proAccess.isAllowed(ProAccess.Feature.EXPORT_1080P)
            button.text = button.text.toString().removeSuffix(" 🔒") + if (allowed) "" else " 🔒"
            button.alpha = if (button.text.startsWith(selectedQuality.label)) 1f else 0.6f
        }
    }

    private fun showProDialog(feature: String) {
        android.app.AlertDialog.Builder(this)
            .setTitle("Shorts Cutter AI PRO")
            .setMessage("$feature.\\n\\nPRO: 299 ₽/месяц или 1 490 ₽ навсегда.\\nПокупка и активация появятся после подключения защищённой оплаты.")
            .setPositiveButton("Понятно", null)
            .show()
    }

    private fun outputWidth(): Int = if (selectedFormat == VideoFormat.LANDSCAPE)
        selectedQuality.shortSide * 16 / 9 else selectedQuality.shortSide

    private fun outputHeight(): Int = if (selectedFormat == VideoFormat.LANDSCAPE)
        selectedQuality.shortSide else selectedQuality.shortSide * 16 / 9

    private fun updateCreateButtonText() {
        createButton.text = "✂ СОЗДАТЬ ВИДЕО " + selectedFormat.label + " · " + selectedQuality.label
    }

    private fun showVideoInfo(uri: Uri) {
        val name = contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && index >= 0) cursor.getString(index) else "Видео"
        } ?: "Видео"
        try {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(this, uri)
                videoDurationMs = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION
                )?.toLongOrNull() ?: 0L
            } finally {
                retriever.release()
            }
            val seconds = videoDurationMs / 1000
            videoInfo.text = "📹 $name\n⏱ Длительность: ${seconds / 60} мин. ${seconds % 60} сек."
            statusInfo.text = "Видео готово. Выбран формат ${selectedFormat.label}."
            createButton.isEnabled = videoDurationMs > 0
            smartButton.isEnabled = videoDurationMs > 0
            manualCutButton.isEnabled = videoDurationMs > 0
            previewButton.isEnabled = videoDurationMs > 0
            timeline.max = (videoDurationMs / 1000L).toInt().coerceAtLeast(1)
            timeline.progress = 0
            timeline.isEnabled = true
            timelineInfo.text = "00:00 / ${formatTime(videoDurationMs)}"
            previewPlayer?.release()
            previewPlayer = ExoPlayer.Builder(this).build().also { player ->
                videoPreview.player = player
                player.setMediaItem(MediaItem.fromUri(uri))
                player.prepare()
                player.pause()
            }
        } catch (e: Exception) {
            videoInfo.text = "Не удалось прочитать это видео"
            statusInfo.text = e.message ?: "Ошибка чтения видео"
            createButton.isEnabled = false
            smartButton.isEnabled = false
            manualCutButton.isEnabled = false
            previewButton.isEnabled = false
        }
    }

    private var smartSegments: List<Long> = emptyList()
    private var currentTransformer: Transformer? = null
    private var totalClips = 0
    private var currentClip = 0
    private var currentClipMs = 0L

    private fun previewManualCut() {
        val uri = selectedVideo ?: return
        val startSeconds = startTimeInput.text.toString().toLongOrNull()
        val endSeconds = endTimeInput.text.toString().toLongOrNull()
        if (startSeconds == null || endSeconds == null || startSeconds < 0 || endSeconds <= startSeconds) {
            statusInfo.text = "Укажи корректное время для предпросмотра."
            return
        }
        val startMs = startSeconds * 1000L
        val endMs = endSeconds * 1000L
        if (endMs > videoDurationMs) {
            statusInfo.text = "Конец фрагмента выходит за длительность видео."
            return
        }

        previewStopTask?.let { previewHandler.removeCallbacks(it) }
        previewPlayer?.release()
        previewPlayer = null
        try {
            val clipping = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(startMs)
                .setEndPositionMs(endMs)
                .build()
            val item = MediaItem.Builder()
                .setUri(uri)
                .setClippingConfiguration(clipping)
                .build()
            val player = ExoPlayer.Builder(this).build()
            previewPlayer = player
            videoPreview.player = player
            player.setMediaItem(item)
            player.prepare()
            player.playWhenReady = true
            statusInfo.text = "▶ Загружаю предпросмотр: $startSeconds–$endSeconds сек."
            player.addListener(object : androidx.media3.common.Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == androidx.media3.common.Player.STATE_READY) {
                        statusInfo.text = "▶ Предпросмотр: $startSeconds–$endSeconds сек."
                    } else if (playbackState == androidx.media3.common.Player.STATE_ENDED) {
                        statusInfo.text = "Предпросмотр завершён. Можно обрезать этот фрагмент."
                    }
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    statusInfo.text = "Ошибка предпросмотра: ${error.message ?: "формат видео не поддерживается"}"
                }
            })
        } catch (e: Exception) {
            statusInfo.text = "Не удалось запустить предпросмотр: ${e.message ?: "ошибка плеера"}"
        }
    }

    private fun createManualCut() {
        val uri = selectedVideo ?: return
        val startSeconds = startTimeInput.text.toString().toLongOrNull()
        val endSeconds = endTimeInput.text.toString().toLongOrNull()
        if (startSeconds == null || endSeconds == null || startSeconds < 0 || endSeconds <= startSeconds) {
            statusInfo.text = "Укажи корректное время: конец должен быть больше начала."
            return
        }
        val startMs = startSeconds * 1000L
        val endMs = endSeconds * 1000L
        if (endMs > videoDurationMs) {
            statusInfo.text = "Конец фрагмента выходит за длительность видео."
            return
        }
        startExport(uri, listOf(startMs), endMs - startMs)
    }

    private fun createShorts() {
        val uri = selectedVideo ?: return
        val clipMs = min(clipLengthSeconds * 1000L, videoDurationMs)
        val count = min(5, max(1, ceil(videoDurationMs.toDouble() / clipMs).toInt()))
        val starts = (0 until count).map { index ->
            if (count == 1) 0L else ((videoDurationMs - clipMs).toDouble() * index / (count - 1)).toLong()
        }
        startExport(uri, starts)
    }

    private fun findSmartMoments() {
        val uri = selectedVideo ?: return
        smartButton.isEnabled = false
        createButton.isEnabled = false
        statusInfo.text = "✨ Анализирую смену кадров, звук и паузы. Подожди…"
        smartButton.text = "⏳ АНАЛИЗИРУЮ…"
        worker.execute {
            try {
                val starts = analyzeSmartMoments(uri) { done, total ->
                    runOnUiThread { statusInfo.text = "✨ Анализ видео: $done из $total проверок…" }
                }
                runOnUiThread {
                    smartButton.isEnabled = true
                    smartButton.text = "✨ НАЙТИ ЛУЧШИЕ МОМЕНТЫ"
                    createButton.isEnabled = true
                    if (starts.isEmpty()) {
                        statusInfo.text = "Не удалось найти подходящие фрагменты. Попробуй обычную нарезку."
                    } else {
                        statusInfo.text = "✨ Найдено фрагментов: ${starts.size}. Начинаю нарезку…"
                        startExport(uri, starts)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    smartButton.isEnabled = true
                    smartButton.text = "✨ НАЙТИ ЛУЧШИЕ МОМЕНТЫ"
                    createButton.isEnabled = true
                    statusInfo.text = "Ошибка анализа: ${e.message ?: "неизвестная ошибка"}"
                }
            }
        }
    }

    // Локально оцениваем изменение изображения между соседними секундными кадрами.
    private fun analyzeSmartMoments(uri: Uri, onProgress: (Int, Int) -> Unit): List<Long> {
        val retriever = MediaMetadataRetriever()
        val scores = ArrayList<Double>()
        val sampleIntervalMs = max(2000L, ceil(videoDurationMs / 180.0 / 1000.0).toLong() * 1000L)
        val totalSamples = ceil(videoDurationMs.toDouble() / sampleIntervalMs).toInt().coerceAtLeast(1)
        try {
            retriever.setDataSource(this, uri)
            var previous: Bitmap? = null
            var time = 0L
            var sampleNumber = 0
            while (time < videoDurationMs && sampleNumber < totalSamples) {
                val frame = retriever.getFrameAtTime(time * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frame != null) {
                    val current = Bitmap.createScaledBitmap(frame, 32, 18, true)
                    if (current !== frame) frame.recycle()
                    val old = previous
                    if (old != null) {
                        var difference = 0.0
                        var samples = 0
                        for (y in 0 until 18 step 2) {
                            for (x in 0 until 32 step 2) {
                                val a = old.getPixel(x, y)
                                val b = current.getPixel(x, y)
                                val dr = ((a shr 16) and 255) - ((b shr 16) and 255)
                                val dg = ((a shr 8) and 255) - ((b shr 8) and 255)
                                val db = (a and 255) - (b and 255)
                                difference += (kotlin.math.abs(dr) + kotlin.math.abs(dg) + kotlin.math.abs(db)) / 3.0
                                samples++
                            }
                        }
                        scores.add(if (samples > 0) difference / samples else 0.0)
                        old.recycle()
                    }
                    previous = current
                } else {
                    scores.add(0.0)
                }
                sampleNumber++
                if (sampleNumber % 3 == 0 || sampleNumber == totalSamples) onProgress(sampleNumber, totalSamples)
                time += sampleIntervalMs
            }
            previous?.recycle()
        } finally {
            retriever.release()
        }

        val clipMs = min(clipLengthSeconds * 1000L, videoDurationMs)
        if (videoDurationMs <= clipMs) return listOf(0L)
        onProgress(totalSamples, totalSamples)
        val audioLevels = analyzeAudioLevels(uri)
        val candidates = ArrayList<Pair<Long, Double>>()
        var start = 0L
        while (start <= videoDurationMs - clipMs) {
            val first = (start / sampleIntervalMs).toInt().coerceIn(0, max(0, scores.size - 1))
            val last = ((start + clipMs) / sampleIntervalMs).toInt().coerceIn(first, max(0, scores.size - 1))
            val end = min(last + 1, scores.size)
            // Приводим изменение картинки к шкале 0..1, как и громкость звука.
            // Без нормализации визуальная шкала 0..255 полностью подавляла аудио 0..1.
            val visualWindow = if (scores.isEmpty() || end <= first) emptyList()
                else scores.subList(first, end).map { (it / 255.0).coerceIn(0.0, 1.0) }
            val visualScore = if (visualWindow.isEmpty()) 0.0 else visualWindow.average()
            // Пиковые изменения важнее равномерного мелкого движения на протяжении всего клипа.
            val visualBursts = if (visualWindow.isEmpty()) 0.0 else {
                val sorted = visualWindow.sortedDescending()
                sorted.take(max(1, ceil(sorted.size * 0.25).toInt())).average()
            }
            val audioStart = (start / 1000L).toInt().coerceIn(0, max(0, audioLevels.size - 1))
            val audioEnd = ((start + clipMs) / 1000L).toInt().coerceIn(audioStart, max(0, audioLevels.size - 1))
            val audioWindow = if (audioLevels.isEmpty() || audioEnd < audioStart) emptyList()
                else audioLevels.subList(audioStart, audioEnd + 1)
            val audioScore = if (audioWindow.isEmpty()) 0.0
                else audioWindow.average().coerceIn(0.0, 1.0)
            // Разброс громкости выделяет нарастания, акценты и смены звуковой активности.
            val audioDynamics = if (audioWindow.size < 2) 0.0 else {
                val mean = audioWindow.average()
                kotlin.math.sqrt(audioWindow.map { (it - mean) * (it - mean) }.average()).coerceIn(0.0, 0.5) * 2.0
            }
            // Доля активных секунд — вспомогательный признак, а не распознавание речи.
            val activeRatio = if (audioWindow.isEmpty()) 0.0
                else audioWindow.count { it >= 0.10 }.toDouble() / audioWindow.size
            // Оцениваем всплески и динамику, а не только среднюю громкость/движение.
            val combinedScore = if (audioWindow.isEmpty())
                visualScore * 0.55 + visualBursts * 0.45
            else visualScore * 0.20 + visualBursts * 0.25 +
                audioScore * 0.15 + audioDynamics * 0.25 + activeRatio * 0.15
            candidates.add(start to combinedScore)
            start += 2000L
        }
        val selected = ArrayList<Long>()
        candidates.sortedByDescending { it.second }.forEach { candidate ->
            if (selected.size < 5 && selected.all { kotlin.math.abs(it - candidate.first) >= clipMs }) {
                selected.add(candidate.first)
            }
        }
        if (selected.isEmpty()) selected.add(0L)
        return selected.sorted()
    }

    // Локально декодируем звук и оцениваем его среднюю громкость по секундам.
    private fun analyzeAudioLevels(uri: Uri): List<Double> {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        val sums = ArrayList<Double>()
        val counts = ArrayList<Long>()
        try {
            extractor.setDataSource(this, uri, null)
            var audioTrack = -1
            for (i in 0 until extractor.trackCount) {
                val trackFormat = extractor.getTrackFormat(i)
                val trackMime = trackFormat.getString(MediaFormat.KEY_MIME) ?: continue
                if (trackMime.startsWith("audio/")) {
                    audioTrack = i
                    break
                }
            }
            if (audioTrack < 0) return emptyList()
            extractor.selectTrack(audioTrack)
            val inputFormat = extractor.getTrackFormat(audioTrack)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return emptyList()
            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()
            val info = MediaCodec.BufferInfo()
            var inputEnded = false
            var outputEnded = false
            var guard = 0
            while (!outputEnded && guard++ < 30000) {
                if (!inputEnded) {
                    val inputIndex = decoder.dequeueInputBuffer(2000)
                    if (inputIndex >= 0) {
                        val inputBuffer = decoder.getInputBuffer(inputIndex)
                        if (inputBuffer != null) {
                            inputBuffer.clear()
                            val size = extractor.readSampleData(inputBuffer, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputEnded = true
                            } else {
                                decoder.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }
                val outputIndex = decoder.dequeueOutputBuffer(info, 2000)
                if (outputIndex >= 0) {
                    val outputBuffer = decoder.getOutputBuffer(outputIndex)
                    if (outputBuffer != null && info.size > 0) {
                        outputBuffer.order(ByteOrder.LITTLE_ENDIAN)
                        val second = (info.presentationTimeUs / 1000000L).toInt().coerceAtLeast(0)
                        val sampleCount = info.size / 2
                        if (sampleCount > 0) {
                            while (sums.size <= second) {
                                sums.add(0.0)
                                counts.add(0L)
                            }
                            var absoluteSum = 0.0
                            for (sample in 0 until sampleCount) {
                                absoluteSum += kotlin.math.abs(outputBuffer.getShort(info.offset + sample * 2).toInt()).toDouble()
                            }
                            sums[second] = sums[second] + absoluteSum
                            counts[second] = counts[second] + sampleCount
                        }
                    }
                    outputEnded = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    decoder.releaseOutputBuffer(outputIndex, false)
                }
            }
            val levels = sums.indices.map { index ->
                if (counts[index] > 0L) sums[index] / counts[index] / 32768.0 else 0.0
            }
            val peak = levels.maxOrNull() ?: 0.0
            return if (peak > 0.0) levels.map { it / peak } else levels
        } catch (_: Exception) {
            return emptyList()
        } finally {
            try { decoder?.stop() } catch (_: Exception) { }
            try { decoder?.release() } catch (_: Exception) { }
            extractor.release()
        }
    }

    private fun startExport(uri: Uri, starts: List<Long>, clipDurationMs: Long = min(clipLengthSeconds * 1000L, videoDurationMs)) {
        val remaining = trialAccess.remainingExports()
        if (remaining <= 0) {
            showProDialog("Бесплатный лимит — 3 готовых клипа в сутки — исчерпан. Лимит обновится завтра.")
            statusInfo.text = trialAccess.statusLabel()
            return
        }
        val allowedStarts = starts.take(remaining)
        createButton.isEnabled = false
        smartButton.isEnabled = false
        manualCutButton.isEnabled = false
        currentClip = 0
        currentClipMs = clipDurationMs
        smartSegments = allowedStarts
        totalClips = allowedStarts.size
        val note = if (starts.size > allowedStarts.size) " (по дневному лимиту)" else ""
        statusInfo.text = "Подготовка ${allowedStarts.size} клипов${note} · ${selectedFormat.label}, ${selectedQuality.label}…"
        exportNextClip(uri)
    }

    private fun exportNextClip(uri: Uri) {
        if (currentClip >= totalClips) {
            statusInfo.text = "Готово! Создано клипов: $totalClips\\nФормат: ${selectedFormat.width}×${selectedFormat.height} (${selectedFormat.label})\\nПапка: Фильмы/ShortsCutter"
            Toast.makeText(this, "Видео " + selectedFormat.label + " сохранено: " + totalClips, Toast.LENGTH_LONG).show()
            createButton.isEnabled = true
            smartButton.isEnabled = true
            manualCutButton.isEnabled = selectedVideo != null
            statusInfo.text = "${statusInfo.text}\n${trialAccess.statusLabel()}"
            return
        }

        val index = currentClip
        val startMs = smartSegments.getOrNull(index) ?: 0L
        val endMs = startMs + currentClipMs
        val tempFile = File(cacheDir, "shorts_${System.currentTimeMillis()}_${index + 1}.mp4")

        try {
            val mediaItem = MediaItem.Builder()
                .setUri(uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(startMs)
                        .setEndPositionMs(endMs)
                        .build()
                )
                .build()
            val videoEffects = if (selectedFormat == VideoFormat.SQUARE) {
                listOf(
                    GaussianBlurWithFrameOverlaid(
                        36f,
                        2f,
                        1f,
                        0.5625f
                    ),
                    Presentation.createForWidthAndHeight(
                        outputWidth(),
                        outputHeight(),
                        Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                    )
                )
            } else {
                listOf(
                    Presentation.createForWidthAndHeight(
                        outputWidth(),
                        outputHeight(),
                        Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                    )
                )
            }
            val editedItem = EditedMediaItem.Builder(mediaItem)
                .setEffects(Effects(emptyList(), videoEffects))
                .build()

            val transformer = Transformer.Builder(this)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(
                        composition: androidx.media3.transformer.Composition,
                        exportResult: ExportResult
                    ) {
                        currentTransformer = null
                        worker.execute {
                            try {
                                saveToMovies(tempFile, index + 1)
                                trialAccess.recordExport()
                                tempFile.delete()
                                runOnUiThread {
                                    currentClip++
                                    statusInfo.text = "Обработано клипов: $currentClip из $totalClips"
                                    exportNextClip(uri)
                                }
                            } catch (e: Exception) {
                                tempFile.delete()
                                runOnUiThread {
                                    statusInfo.text = "Ошибка сохранения: ${e.message ?: "неизвестная ошибка"}"
                                    createButton.isEnabled = true
                                    smartButton.isEnabled = true
                                    manualCutButton.isEnabled = selectedVideo != null
                                }
                            }
                        }
                    }

                    override fun onError(
                        composition: androidx.media3.transformer.Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        currentTransformer = null
                        tempFile.delete()
                        statusInfo.text = "Ошибка кодирования: ${exportException.message ?: "неизвестная ошибка"}"
                        createButton.isEnabled = true
                        smartButton.isEnabled = true
                        manualCutButton.isEnabled = selectedVideo != null
                    }
                })
                .build()

            currentTransformer = transformer
            transformer.start(editedItem, tempFile.absolutePath)
        } catch (e: Exception) {
            currentTransformer = null
            tempFile.delete()
            statusInfo.text = "Ошибка запуска обработки: ${e.message ?: "неизвестная ошибка"}"
            createButton.isEnabled = true
            smartButton.isEnabled = true
            manualCutButton.isEnabled = selectedVideo != null
        }
    }

    private fun saveToMovies(source: File, number: Int) {
        val fileName = "Shorts_${System.currentTimeMillis()}_$number.mp4"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/ShortsCutter")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val outputUri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Не удалось создать файл результата")
            try {
                contentResolver.openOutputStream(outputUri)?.use { output ->
                    source.inputStream().use { input -> input.copyTo(output) }
                } ?: throw IllegalStateException("Не удалось записать видео")
                contentResolver.update(outputUri, ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }, null, null)
            } catch (e: Exception) {
                contentResolver.delete(outputUri, null, null)
                throw e
            }
        } else {
            val folder = File(getExternalFilesDir(Environment.DIRECTORY_MOVIES), "ShortsCutter")
            if (!folder.exists()) folder.mkdirs()
            source.copyTo(File(folder, fileName), overwrite = true)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        previewStopTask?.let { previewHandler.removeCallbacks(it) }
        previewHandler.removeCallbacks(timelineTick)
        videoPreview.player = null
        previewPlayer?.release()
        previewPlayer = null
        currentTransformer?.cancel()
        currentTransformer = null
        worker.shutdown()
    }
}
