package com.shortscutter.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaRecorder
import android.os.Build
import android.view.Surface
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * First native rendering backend: procedural animated scenes encoded to H.264/MP4.
 * Everything runs on-device; this is motion-graphics generation, not a diffusion model.
 */
class NativeVideoRenderer(private val context: Context) {
    fun render(prompt: String, seconds: Int, style: String, output: File, onProgress: (Int, Int) -> Unit) {
        val width = 720
        val height = 1280
        val fps = 24
        val totalFrames = seconds.coerceIn(12, 60) * fps
        val recorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        var surface: Surface? = null
        var started = false
        try {
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            recorder.setVideoSize(width, height)
            recorder.setVideoFrameRate(fps)
            recorder.setVideoEncodingBitRate(5_000_000)
            recorder.setOutputFile(output.absolutePath)
            recorder.prepare()
            surface = recorder.surface
            recorder.start()
            started = true
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val title = makeTitle(prompt)
            val sceneTexts = makeSceneTexts(prompt)
            for (frame in 0 until totalFrames) {
                val canvas = surface.lockCanvas(null)
                try {
                    drawFrame(canvas, paint, frame, totalFrames, title, sceneTexts, style, width, height)
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }
                if (frame % 6 == 0 || frame == totalFrames - 1) onProgress(frame + 1, totalFrames)
                Thread.sleep(1000L / fps)
            }
            recorder.stop()
            started = false
        } finally {
            if (started) runCatching { recorder.stop() }
            runCatching { surface?.release() }
            recorder.release()
        }
    }

    private fun drawFrame(c: Canvas, p: Paint, frame: Int, total: Int, title: String, sceneTexts: List<String>, style: String, w: Int, h: Int) {
        val t = frame.toFloat() / total
        val scene = (t * 3f).toInt().coerceAtMost(2)
        val local = (t * 3f) - scene
        val neon = style == "Неон"
        val energetic = style == "Энергичный"
        val base = when (scene) { 0 -> Color.rgb(8, 18, 38); 1 -> Color.rgb(20, 13, 39); else -> Color.rgb(8, 30, 39) }
        c.drawColor(base)
        val variation = (promptHash(style, title) % 70).toInt()
        val accent = if (neon) Color.rgb(0, 185 + variation, 210 + variation / 2) else if (energetic) Color.rgb(225 + variation / 3, 85 + variation, 45) else Color.rgb(70 + variation, 135 + variation / 2, 235)
        val cx = w / 2f
        val cy = h * 0.43f
        val pulse = 1f + 0.08f * sin(frame * 2.0 * PI / 48.0).toFloat()
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        when (scene) {
            0 -> for (i in 0..11) {
                val phase = frame * 0.035f + i * (2f * PI.toFloat() / 12f)
                val radius = 150f + i * 27f + 20f * sin(phase)
                p.color = Color.argb((24 - i).coerceAtLeast(4) * 5, Color.red(accent), Color.green(accent), Color.blue(accent))
                c.drawCircle(cx + cos(phase) * 35f, cy + sin(phase) * 35f, radius * pulse, p)
            }
            1 -> for (i in 0..8) {
                val offset = ((frame * 13 + i * 151) % 950).toFloat()
                p.color = Color.argb(150, Color.red(accent), Color.green(accent), Color.blue(accent))
                c.drawRoundRect(RectF(80f + i * 55f, 260f + offset, 130f + i * 55f, 285f + offset), 12f, 12f, p)
            }
            else -> for (i in 0..35) {
                val angle = i * (2f * PI.toFloat() / 36f) + frame * 0.012f
                val inner = 90f + 20f * sin(frame * 0.05f + i)
                val outer = 240f + 35f * cos(frame * 0.04f + i)
                p.color = Color.argb(100 + (i % 5) * 25, Color.red(accent), Color.green(accent), Color.blue(accent))
                c.drawLine(cx + cos(angle) * inner, cy + sin(angle) * inner, cx + cos(angle) * outer, cy + sin(angle) * outer, p)
            }
        }
        p.style = Paint.Style.FILL
        p.color = Color.argb(35, 255, 255, 255)
        val grid = 90f
        for (x in 0..8) c.drawRect(x * grid, 0f, x * grid + 1f, h.toFloat(), p)
        for (y in 0..14) c.drawRect(0f, y * grid, w.toFloat(), y * grid + 1f, p)

        val shift = (1f - local) * 70f
        p.color = accent
        c.drawRoundRect(RectF(70f, 160f + shift, w - 70f, 166f + shift), 3f, 3f, p)
        p.color = Color.WHITE
        p.textAlign = Paint.Align.CENTER
        p.typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD)
        p.textSize = 58f
        val lines = wrap(title, 18)
        var y = 270f + shift
        for (line in lines.take(3)) { c.drawText(line, cx, y, p); y += 72f }
        p.textSize = 28f
        p.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        p.color = Color.rgb(205, 220, 245)
        val body = wrap(sceneTexts[scene.coerceIn(0, sceneTexts.lastIndex)], 34).take(5)
        y = 850f - shift * 0.4f
        for (line in body) { c.drawText(line, cx, y, p); y += 42f }
        p.color = accent
        p.textSize = 22f
        p.typeface = android.graphics.Typeface.DEFAULT_BOLD
        c.drawText("СЦЕНА ${scene + 1}/3", cx, 1160f, p)
    }

    private fun makeTitle(prompt: String): String {
        val clean = prompt.replace(Regex("[\\r\\n]+"), " ").trim()
        val quoted = Regex("«([^»]+)»").find(clean)?.groupValues?.get(1)
        return (quoted ?: clean.substringBefore(".").take(58)).ifBlank { "Новая история" }
    }

    private fun promptHash(style: String, title: String): Long = (style + title).hashCode().toLong().let { kotlin.math.abs(it) }

    private fun makeSceneTexts(prompt: String): List<String> {
        val topic = Regex("«([^»]+)»").find(prompt)?.groupValues?.get(1) ?: prompt.take(90)
        val details = prompt.lines().map { it.trim() }.filter { it.length > 18 && !it.startsWith("Создай") && !it.startsWith("Не копируй") }
        val fallback = listOf("Завязка: $topic", "Развитие: покажи действие и изменение ситуации по теме $topic", "Финал: неожиданный поворот и сильная заключительная сцена по теме $topic")
        return (details + fallback).distinct().take(3).let { values -> if (values.size >= 3) values else values + fallback.drop(values.size) }
    }

    private fun wrap(value: String, limit: Int): List<String> {
        val words = value.split(Regex("\\s+")).filter { it.isNotBlank() }
        val lines = mutableListOf<String>()
        var line = ""
        for (word in words) {
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (candidate.length > limit && line.isNotEmpty()) { lines.add(line); line = word }
            else line = candidate
        }
        if (line.isNotEmpty()) lines.add(line)
        return lines
    }
}
