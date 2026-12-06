package com.shortscutter.app

import android.content.ContentValues
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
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
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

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
            text = "Автоматическая нарезка видео на короткие клипы"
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
        durationButtons.forEach { durationRow.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }

        createButton = Button(this).apply {
            text = "✂ СОЗДАТЬ SHORTS"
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
            statusInfo.text = "Видео готово. Нажми «Создать Shorts»."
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
        statusInfo.text = "Подготовка видео…"
        worker.execute {
            try {
                val clipMs = min(clipLengthSeconds * 1000L, videoDurationMs)
                val count = min(5, max(1, ceil(videoDurationMs.toDouble() / clipMs).toInt()))
                val saved = mutableListOf<String>()
                for (i in 0 until count) {
                    val startMs = if (count == 1) 0L else
                        ((videoDurationMs - clipMs).toDouble() * i / (count - 1)).toLong()
                    val label = exportClip(uri, startMs * 1000L, (startMs + clipMs) * 1000L, i + 1)
                    saved.add(label)
                    runOnUiThread { statusInfo.text = "Создано клипов: ${i + 1} из $count" }
                }
                runOnUiThread {
                    statusInfo.text = "Готово! Создано клипов: $count\nПапка: Фильмы/ShortsCutter"
                    Toast.makeText(this, "Shorts сохранены: $count", Toast.LENGTH_LONG).show()
                    createButton.isEnabled = true
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusInfo.text = "Ошибка нарезки: ${e.message ?: "неизвестная ошибка"}"
                    createButton.isEnabled = true
                }
            }
        }
    }

    private fun exportClip(uri: Uri, startUs: Long, endUs: Long, number: Int): String {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var outputPath: String? = null
        var outputUri: Uri? = null
        var pending = false
        try {
            val pfd = contentResolver.openFileDescriptor(uri, "r")
                ?: throw IllegalStateException("Не удалось открыть исходное видео")
            pfd.use { extractor.setDataSource(it.fileDescriptor) }

            val trackMap = mutableMapOf<Int, Int>()
            for (track in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(track)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(track)
                    trackMap[track] = trackMap.size
                }
            }
            if (trackMap.isEmpty()) throw IllegalStateException("В видео нет аудио- или видеодорожки")

            val fileName = "Shorts_${System.currentTimeMillis()}_$number.mp4"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/ShortsCutter")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                outputUri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Не удалось создать файл результата")
                pending = true
                val descriptor = contentResolver.openFileDescriptor(outputUri, "w")
                    ?: throw IllegalStateException("Не удалось сохранить результат")
                descriptor.use {
                    muxer = MediaMuxer(it.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    writeSamples(extractor, muxer!!, trackMap, startUs, endUs)
                }
                contentResolver.update(outputUri, ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }, null, null)
                pending = false
            } else {
                val folder = File(getExternalFilesDir(Environment.DIRECTORY_MOVIES), "ShortsCutter")
                if (!folder.exists()) folder.mkdirs()
                val file = File(folder, fileName)
                outputPath = file.absolutePath
                muxer = MediaMuxer(outputPath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                writeSamples(extractor, muxer, trackMap, startUs, endUs)
            }
            return fileName
        } catch (e: Exception) {
            if (pending && outputUri != null) contentResolver.delete(outputUri, null, null)
            if (outputPath != null) File(outputPath).delete()
            throw e
        } finally {
            try { muxer?.release() } catch (_: Exception) { }
            extractor.release()
        }
    }

    private fun writeSamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        trackMap: Map<Int, Int>,
        startUs: Long,
        endUs: Long
    ) {
        for (track in trackMap.keys) muxer.addTrack(extractor.getTrackFormat(track))
        muxer.start()
        extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val buffer = ByteBuffer.allocate(2 * 1024 * 1024)
        val info = android.media.MediaCodec.BufferInfo()
        while (true) {
            val sourceTrack = extractor.sampleTrackIndex
            if (sourceTrack < 0) break
            val sampleTime = extractor.sampleTime
            if (sampleTime > endUs) break
            if (sampleTime >= startUs && trackMap.containsKey(sourceTrack)) {
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = sampleTime - startUs
                info.flags = extractor.sampleFlags
                muxer.writeSampleData(trackMap.getValue(sourceTrack), buffer, info)
            }
            if (!extractor.advance()) break
        }
        muxer.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.shutdown()
    }
}
