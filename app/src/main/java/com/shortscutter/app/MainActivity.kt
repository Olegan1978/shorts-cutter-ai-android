
package com.shortscutter.app

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.media.MediaMetadataRetriever
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var videoInfo: TextView
    private lateinit var analyzeButton: Button
    private var selectedVideo: Uri? = null

    private val videoPicker =
        registerForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                selectedVideo = uri
                showVideoInfo(uri)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(36, 40, 36, 40)
            setBackgroundColor(0xFF101522.toInt())
        }

        val title = TextView(this).apply {
            text = "🎬 SHORTS CUTTER AI"
            textSize = 27f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(this).apply {
            text = "Автоматическая нарезка видео"
            textSize = 16f
            setTextColor(0xFFB0BEC5.toInt())
            gravity = Gravity.CENTER
        }

        val selectButton = Button(this).apply {
            text = "📁 ВЫБРАТЬ ВИДЕО"
            setOnClickListener {
                videoPicker.launch(arrayOf("video/*"))
            }
        }

        videoInfo = TextView(this).apply {
            text = "Видео ещё не выбрано"
            textSize = 16f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }

        analyzeButton = Button(this).apply {
            text = "🤖 НАЙТИ ИНТЕРЕСНЫЕ МОМЕНТЫ"
            isEnabled = false
            setOnClickListener {
                Toast.makeText(
                    this@MainActivity,
                    "AI-анализ подключим на следующем этапе",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        layout.addView(title, params())
        layout.addView(subtitle, params())
        layout.addView(selectButton, params())
        layout.addView(videoInfo, params())
        layout.addView(analyzeButton, params())

        setContentView(layout)
    }

    private fun params(): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            setMargins(0, 18, 0, 18)
        }
    }

    private fun showVideoInfo(uri: Uri) {
        val name = contentResolver.query(
            uri,
            null,
            null,
            null,
            null
        )?.use { cursor ->
            val index = cursor.getColumnIndex(
                OpenableColumns.DISPLAY_NAME
            )
            if (cursor.moveToFirst() && index >= 0) {
                cursor.getString(index)
            } else {
                "Видео"
            }
        } ?: "Видео"

        val duration = try {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(this, uri)
            val ms = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION
            )?.toLongOrNull() ?: 0L
            retriever.release()

            val seconds = ms / 1000
            "%02d:%02d".format(seconds / 60, seconds % 60)
        } catch (e: Exception) {
            "Не определена"
        }

        videoInfo.text = "📹 $name\n⏱ Длительность: $duration"
        analyzeButton.isEnabled = true
    }
}
