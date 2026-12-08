package com.shortscutter.app.analysis

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Local, dependency-free visual highlight detector.
 *
 * It deliberately does not use audio loudness as the primary signal. It samples
 * decoded frames and combines motion, scene changes, visual activity, contrast
 * and colour intensity. Scores are relative to the source video.
 */
data class FrameFeatures(
    val timeMs: Long,
    val motion: Double,
    val sceneChange: Double,
    val visualActivity: Double,
    val contrast: Double,
    val colourIntensity: Double
)

data class HighlightCandidate(
    val startMs: Long,
    val endMs: Long,
    val score: Int,
    val reasons: List<String>
)

data class VideoAnalysisResult(
    val durationMs: Long,
    val sampleIntervalMs: Long,
    val framesAnalyzed: Int,
    val highlights: List<HighlightCandidate>
)

class LocalHighlightAnalyzer(private val context: Context) {
    fun analyze(
        uri: Uri,
        clipDurationMs: Long = 30_000L,
        maxHighlights: Int = 5,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): VideoAnalysisResult {
        require(clipDurationMs >= 5_000L) { "Длительность фрагмента должна быть не менее 5 секунд" }
        require(maxHighlights in 1..20) { "Количество фрагментов должно быть от 1 до 20" }

        val retriever = MediaMetadataRetriever()
        val features = ArrayList<FrameFeatures>()
        var duration = 0L
        val interval: Long
        try {
            retriever.setDataSource(context, uri)
            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            require(duration > 0L) { "Не удалось определить длительность видео" }
            // Bound work on long videos while retaining at least one sample per second.
            interval = max(750L, (duration / 900L / 250L) * 250L).coerceAtMost(3_000L)
            val total = ((duration + interval - 1L) / interval).toInt().coerceAtLeast(1)
            var previous: Bitmap? = null
            try {
                for (index in 0 until total) {
                    val time = min(index * interval, duration - 1L)
                    val decoded = retriever.getFrameAtTime(time * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST)
                    if (decoded != null) {
                        val frame = Bitmap.createScaledBitmap(decoded, 64, 36, true)
                        if (frame !== decoded) decoded.recycle()
                        val current = extract(frame)
                        val old = previous
                        if (old == null) {
                            features.add(current.copy(timeMs = time))
                        } else {
                            val prior = extract(old)
                            val delta = frameDifference(old, frame)
                            features.add(current.copy(
                                timeMs = time,
                                motion = delta.first,
                                sceneChange = delta.second
                            ))
                            old.recycle()
                        }
                        previous = frame
                    } else {
                        features.add(FrameFeatures(time, 0.0, 0.0, 0.0, 0.0, 0.0))
                    }
                    if (index % 4 == 0 || index == total - 1) onProgress(index + 1, total)
                }
            } finally {
                previous?.recycle()
            }
        } finally {
            retriever.release()
        }

        val clipMs = min(clipDurationMs, duration)
        val candidates = ArrayList<HighlightCandidate>()
        var start = 0L
        val step = max(1_000L, clipMs / 8L)
        while (start + clipMs <= duration + 1L) {
            val end = min(duration, start + clipMs)
            val window = features.filter { it.timeMs >= start && it.timeMs < end }
            if (window.isNotEmpty()) candidates.add(scoreWindow(start, end, window, features))
            if (end >= duration) break
            start += step
        }
        val selected = ArrayList<HighlightCandidate>()
        candidates.sortedByDescending { it.score }.forEach { candidate ->
            if (selected.size < maxHighlights &&
                selected.all { candidate.startMs >= it.endMs || it.startMs >= candidate.endMs }) {
                selected.add(candidate)
            }
        }
        return VideoAnalysisResult(duration, interval, features.size, selected.sortedBy { it.startMs })
    }

    private fun extract(bitmap: Bitmap): FrameFeatures {
        var sum = 0.0
        var sumSq = 0.0
        var saturation = 0.0
        var edges = 0.0
        var count = 0
        val width = bitmap.width
        val height = bitmap.height
        var previousLuma = 0.0
        for (y in 0 until height step 2) {
            for (x in 0 until width step 2) {
                val pixel = bitmap.getPixel(x, y)
                val r = (pixel shr 16 and 255) / 255.0
                val g = (pixel shr 8 and 255) / 255.0
                val b = (pixel and 255) / 255.0
                val luma = 0.2126 * r + 0.7152 * g + 0.0722 * b
                sum += luma
                sumSq += luma * luma
                saturation += max(r, max(g, b)) - min(r, min(g, b))
                if (x >= 2) edges += abs(luma - previousLuma)
                previousLuma = luma
                count++
            }
        }
        if (count == 0) return FrameFeatures(0, 0.0, 0.0, 0.0, 0.0, 0.0)
        val mean = sum / count
        val variance = max(0.0, sumSq / count - mean * mean)
        return FrameFeatures(
            0L, 0.0, 0.0,
            (edges / count * 3.0).coerceIn(0.0, 1.0),
            sqrt(variance).coerceIn(0.0, 1.0),
            (saturation / count).coerceIn(0.0, 1.0)
        )
    }

    private fun frameDifference(a: Bitmap, b: Bitmap): Pair<Double, Double> {
        val width = min(a.width, b.width)
        val height = min(a.height, b.height)
        var total = 0.0
        var changed = 0
        var count = 0
        for (y in 0 until height step 2) {
            for (x in 0 until width step 2) {
                val p = a.getPixel(x, y)
                val q = b.getPixel(x, y)
                val d = (abs((p shr 16 and 255) - (q shr 16 and 255)) +
                    abs((p shr 8 and 255) - (q shr 8 and 255)) +
                    abs((p and 255) - (q and 255))) / (3.0 * 255.0)
                total += d
                if (d > 0.22) changed++
                count++
            }
        }
        if (count == 0) return 0.0 to 0.0
        val motion = (total / count).coerceIn(0.0, 1.0)
        val sceneChange = (changed.toDouble() / count).coerceIn(0.0, 1.0)
        return motion to sceneChange
    }

    private fun scoreWindow(
        start: Long,
        end: Long,
        window: List<FrameFeatures>,
        all: List<FrameFeatures>
    ): HighlightCandidate {
        fun average(selector: (FrameFeatures) -> Double) = window.map(selector).average()
        fun peak(selector: (FrameFeatures) -> Double): Double {
            val values = window.map(selector).sortedDescending()
            return values.take(max(1, values.size / 4)).average()
        }
        val motion = average { it.motion }
        val motionPeak = peak { it.motion }
        val scene = peak { it.sceneChange }
        val activity = average { it.visualActivity }
        val contrast = average { it.contrast }
        val colour = average { it.colourIntensity }

        // Relative normalization prevents a static/low-motion video from scoring zero.
        fun relative(value: Double, selector: (FrameFeatures) -> Double): Double {
            val baseline = all.map(selector).sorted()
            if (baseline.isEmpty()) return value
            val p90 = baseline[(baseline.size * 9 / 10).coerceIn(0, baseline.lastIndex)]
            return if (p90 <= 0.0001) value else (value / p90).coerceIn(0.0, 1.0)
        }
        val score = (
            relative(motion, { it.motion }) * 0.24 +
            relative(motionPeak, { it.motion }) * 0.18 +
            relative(scene, { it.sceneChange }) * 0.22 +
            relative(activity, { it.visualActivity }) * 0.16 +
            relative(contrast, { it.contrast }) * 0.10 +
            relative(colour, { it.colourIntensity }) * 0.10
        )
        val reasons = buildList {
            if (motionPeak > 0.18) add("Активное движение")
            if (scene > 0.18) add("Резкая смена сцены")
            if (activity > 0.18) add("Много деталей в кадре")
            if (contrast > 0.16) add("Выраженный визуальный контраст")
            if (colour > 0.28) add("Насыщенная картинка")
            if (isEmpty()) add("Общая визуальная активность")
        }
        return HighlightCandidate(start, end, (score * 100).toInt().coerceIn(1, 100), reasons)
    }
}
