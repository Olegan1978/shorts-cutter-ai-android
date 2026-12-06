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
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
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
        } catch (e: Exception) {
            videoInfo.text = "Не удалось прочитать это видео"
            statusInfo.text = e.message ?: "Ошибка чтения видео"
            createButton.isEnabled = false
        }
    }

    private fun createShorts() {
        val uri = selectedVideo ?: return
        createButton.isEnabled = false
        statusInfo.text = "Подготовка вертикальных клипов…"
        worker.execute {
            try {
                val clipMs = min(clipLengthSeconds * 1000L, videoDurationMs)
                val count = min(5, max(1, ceil(videoDurationMs.toDouble() / clipMs).toInt()))
                for (i in 0 until count) {
                    val startMs = if (count == 1) 0L else
                        ((videoDurationMs - clipMs).toDouble() * i / (count - 1)).toLong()
                    exportVerticalClip(uri, startMs, startMs + clipMs, i + 1)
                    runOnUiThread { statusInfo.text = "Обработано клипов: ${i + 1} из $count" }
                }
                runOnUiThread {
                    statusInfo.text = "Готово! Создано клипов: $count\nФормат: 1080×1920 (9:16)\nПапка: Фильмы/ShortsCutter"
                    Toast.makeText(this, "Вертикальные Shorts сохранены: $count", Toast.LENGTH_LONG).show()
                    createButton.isEnabled = true
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusInfo.text = "Ошибка обработки: ${e.message ?: "неизвестная ошибка"}"
                    createButton.isEnabled = true
                }
            }
        }
    }

    private fun exportVerticalClip(uri: Uri, startMs: Long, endMs: Long, number: Int) {
        val tempFile = File(cacheDir, "shorts_${System.currentTimeMillis()}_$number.mp4")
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

            val latch = CountDownLatch(1)
            val failure = AtomicReference<Throwable?>(null)
            val transformerRef = AtomicReference<Transformer?>(null)

            // Media3 Transformer must be created and controlled on its application thread.
            runOnUiThread {
                try {
                    val transformer = Transformer.Builder(this)
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(
                                composition: androidx.media3.transformer.Composition,
                                exportResult: ExportResult
                            ) {
                                latch.countDown()
                            }

                            override fun onError(
                                composition: androidx.media3.transformer.Composition,
                                exportResult: ExportResult,
                                exportException: ExportException
                            ) {
                                failure.set(exportException)
                                latch.countDown()
                            }
                        })
                        .build()
                    transformerRef.set(transformer)
                    transformer.start(editedItem, tempFile.absolutePath)
                } catch (e: Throwable) {
                    failure.set(e)
                    latch.countDown()
                }
            }

            if (!latch.await(10, TimeUnit.MINUTES)) {
                runOnUiThread { transformerRef.get()?.cancel() }
                throw IllegalStateException("Превышено время ожидания обработки видео")
            }
            failure.get()?.let {
                throw IllegalStateException(it.message ?: "Ошибка кодирования видео", it)
            }
            if (!tempFile.exists() || tempFile.length() == 0L) {
                throw IllegalStateException("Не удалось создать видеофайл")
            }
            saveToMovies(tempFile, number)
        } finally {
            tempFile.delete()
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
        worker.shutdown()
    }
}
