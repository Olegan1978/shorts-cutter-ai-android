package com.shortscutter.app

import android.content.ContentValues
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.graphics.SurfaceTexture
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.graphics.Bitmap
import android.widget.LinearLayout
import android.widget.TextView
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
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
    private lateinit var videoPreview: TextureView
    private var previewPlayer: MediaPlayer? = null
    private var previewSurface: Surface? = null
    private val previewHandler = Handler(Looper.getMainLooper())
    private var previewStopTask: Runnable? = null
    private var pendingPreviewStartMs = 0L
    private var pendingPreviewDurationMs = 0L
    private lateinit var durationButtons: List<Button>
    private var selectedVideo: Uri? = null
    private var videoDurationMs = 0L
    private var clipLengthSeconds = 30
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
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 30, 28, 30)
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
        videoPreview = TextureView(this).apply {
            setBackgroundColor(0xFF000000.toInt())
        }
        previewButton = Button(this).apply {
            text = "▶ ПРЕДПРОСМОТР ФРАГМЕНТА"
            isEnabled = false
            setOnClickListener { previewManualCut() }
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
            setOnClickListener { findSmartMoments() }
        }
        createButton = Button(this).apply {
            text = "✂ СОЗДАТЬ SHORTS 9:16"
            isEnabled = false
            setOnClickListener { createShorts() }
        }
        statusInfo = TextView(this).apply {
            text = "Выбери видео и длительность клипа"
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }
        layout.addView(title, params())
        layout.addView(subtitle, params())
        layout.addView(selectButton, params())
        layout.addView(videoInfo, params())
        layout.addView(lengthTitle, params())
        layout.addView(durationRow, params())
        layout.addView(videoPreview, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (210 * resources.displayMetrics.density).toInt()
        ).apply { setMargins(0, 10, 0, 10) })
        layout.addView(previewButton, params())
        layout.addView(manualTitle, params())
        layout.addView(manualTimeRow, params())
        layout.addView(manualCutButton, params())
        layout.addView(smartButton, params())
        layout.addView(createButton, params())
        layout.addView(statusInfo, params())
        setContentView(layout)
        updateDurationButtons()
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
            statusInfo.text = "Видео готово. Результат будет вертикальным 9:16."
            createButton.isEnabled = videoDurationMs > 0
            smartButton.isEnabled = videoDurationMs > 0
            manualCutButton.isEnabled = videoDurationMs > 0
            previewButton.isEnabled = videoDurationMs > 0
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

        pendingPreviewStartMs = startMs
        pendingPreviewDurationMs = endMs - startMs
        previewStopTask?.let { previewHandler.removeCallbacks(it) }
        releasePreviewPlayer()
        if (videoPreview.isAvailable) {
            preparePreview(uri)
        } else {
            videoPreview.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                    videoPreview.surfaceTextureListener = null
                    preparePreview(uri)
                }
                override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}
                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                    releasePreviewPlayer()
                    return true
                }
                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
            }
            statusInfo.text = "Подготовка предпросмотра…"
        }
    }

    private fun preparePreview(uri: Uri) {
        try {
            val surfaceTexture = videoPreview.surfaceTexture ?: return
            val surface = Surface(surfaceTexture)
            previewSurface = surface
            val player = MediaPlayer()
            previewPlayer = player
            player.setSurface(surface)
            player.setDataSource(this, uri)
            player.setOnPreparedListener { mediaPlayer ->
                mediaPlayer.seekTo(pendingPreviewStartMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                mediaPlayer.start()
                statusInfo.text = "▶ Предпросмотр фрагмента"
                val stopTask = Runnable {
                    previewPlayer?.let {
                        if (it.isPlaying) it.pause()
                    }
                    statusInfo.text = "Предпросмотр завершён. Можно обрезать этот фрагмент."
                }
                previewStopTask = stopTask
                previewHandler.postDelayed(stopTask, pendingPreviewDurationMs)
            }
            player.setOnErrorListener { _, _, _ ->
                statusInfo.text = "Не удалось воспроизвести предпросмотр этого видео."
                releasePreviewPlayer()
                true
            }
            player.prepareAsync()
        } catch (e: Exception) {
            statusInfo.text = "Ошибка предпросмотра: ${e.message ?: "неизвестная ошибка"}"
            releasePreviewPlayer()
        }
    }

    private fun releasePreviewPlayer() {
        try { previewPlayer?.stop() } catch (_: Exception) {}
        try { previewPlayer?.reset() } catch (_: Exception) {}
        try { previewPlayer?.release() } catch (_: Exception) {}
        previewPlayer = null
        try { previewSurface?.release() } catch (_: Exception) {}
        previewSurface = null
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
        statusInfo.text = "✨ Анализирую видео и ищу динамичные моменты…"
        worker.execute {
            try {
                val starts = analyzeSmartMoments(uri) { done, total ->
                    runOnUiThread { statusInfo.text = "✨ Анализ видео: $done из $total кадров…" }
                }
                runOnUiThread {
                    smartButton.isEnabled = true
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
        val candidates = ArrayList<Pair<Long, Double>>()
        var start = 0L
        while (start <= videoDurationMs - clipMs) {
            val first = (start / sampleIntervalMs).toInt().coerceIn(0, max(0, scores.size - 1))
            val last = ((start + clipMs) / sampleIntervalMs).toInt().coerceIn(first, max(0, scores.size - 1))
            val end = min(last + 1, scores.size)
            val score = if (scores.isEmpty() || end <= first) 0.0 else scores.subList(first, end).average()
            candidates.add(start to score)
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

    private fun startExport(uri: Uri, starts: List<Long>, clipDurationMs: Long = min(clipLengthSeconds * 1000L, videoDurationMs)) {
        createButton.isEnabled = false
        smartButton.isEnabled = false
        currentClip = 0
        currentClipMs = clipDurationMs
        smartSegments = starts
        totalClips = starts.size
        statusInfo.text = "Подготовка ${starts.size} клипов 9:16…"
        exportNextClip(uri)
    }

    private fun exportNextClip(uri: Uri) {
        if (currentClip >= totalClips) {
            statusInfo.text = "Готово! Создано клипов: $totalClips\\nФормат: 1080×1920 (9:16)\\nПапка: Фильмы/ShortsCutter"
            Toast.makeText(this, "Вертикальные Shorts сохранены: $totalClips", Toast.LENGTH_LONG).show()
            createButton.isEnabled = true
            smartButton.isEnabled = true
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
            val verticalEffect = Presentation.createForWidthAndHeight(
                1080,
                1920,
                Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
            )
            val editedItem = EditedMediaItem.Builder(mediaItem)
                .setEffects(Effects(emptyList(), listOf(verticalEffect)))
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
                                    smartButton.isEnabled = true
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
        releasePreviewPlayer()
        currentTransformer?.cancel()
        currentTransformer = null
        worker.shutdown()
    }
}
