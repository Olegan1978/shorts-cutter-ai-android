package com.shortscutter.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.content.pm.ServiceInfo
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

class ClipPipelineWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    private var lastProgressUpdateMs = 0L
    override fun doWork(): Result {
        return try {
            setForegroundAsync(foreground("Подготовка загрузки…", 0)).get(10, TimeUnit.SECONDS)
            val clips = JSONArray(inputData.getString(KEY_CLIPS) ?: "[]")
            require(clips.length() > 0) { "Не выбраны ролики" }
            val paths = ArrayList<String>()
            val credits = StringBuilder()
            for (i in 0 until clips.length()) {
                if (isStopped) return Result.failure()
                val item = clips.getJSONObject(i)
                val title = item.optString("title", "Видео")
                update("Скачиваю ${i + 1} из ${clips.length()}: $title", i * 70 / clips.length())
                val url = item.getString("url")
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 45000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "ShortsCutterAI/1.4")
                }
                val ext = if (url.substringBefore('?').endsWith(".webm", true)) ".webm" else ".mp4"
                val file = File(applicationContext.filesDir, "background_clip_${id}_$i$ext")
                try {
                    val code = connection.responseCode
                    require(code in 200..299) { "HTTP $code" }
                    val type = connection.contentType.orEmpty().lowercase()
                    require(!type.contains("text/html") && !type.contains("application/json")) { "Источник вернул веб-страницу вместо видео" }
                    val expected = connection.contentLengthLong
                    require(expected <= 150L * 1024L * 1024L) { "Файл больше 150 МБ" }
                    var received = 0L
                    connection.inputStream.use { input ->
                        FileOutputStream(file).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                if (isStopped) throw InterruptedException("Загрузка остановлена")
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                received += count
                                if (expected > 0) update("Загружаю ${i + 1}/${clips.length()}: ${(received * 100 / expected).toInt()}%", (i * 70 / clips.length()) + (received * 70 / expected / clips.length()).toInt())
                            }
                        }
                    }
                    require(received > 1024L) { "Получен пустой видеофайл" }
                    if (expected > 0) require(received == expected) { "Загрузка оборвалась" }
                    paths.add(file.absolutePath)
                    credits.append(title).append("\nАвтор: ").append(item.optString("author"))
                        .append("\nЛицензия: ").append(item.optString("license"))
                        .append("\nИсточник: ").append(item.optString("page")).append("\n\n")
                } finally { connection.disconnect() }
            }
            File(applicationContext.filesDir, "clip_attribution_${id}.txt").writeText(credits.toString())
            update("Собираю видео…", 75)
            val width = inputData.getInt(KEY_WIDTH, 720)
            val height = inputData.getInt(KEY_HEIGHT, 1280)
            val output = File(applicationContext.filesDir, "assembled_${id}.mp4")
            DownloadedClipsRenderer(applicationContext).render(paths, output, width, height)
            update("Сохраняю видео в галерею…", 95)
            val saved = saveToGallery(output)
            output.delete()
            paths.forEach { File(it).delete() }
            applicationContext.getSharedPreferences("clip_pipeline", Context.MODE_PRIVATE)
                .edit().putString("last_result", saved).putString("last_state", "Готово: $saved").apply()
            update("Готово — видео в галерее", 100)
            Result.success(Data.Builder().putString("saved_location", saved).build())
        } catch (e: InterruptedException) {
            Result.failure()
        } catch (e: Exception) {
            val detail = e.javaClass.simpleName + ": " + (e.message ?: "без описания")
            applicationContext.getSharedPreferences("clip_pipeline", Context.MODE_PRIVATE)
                .edit().putString("last_state", "Ошибка: " + detail).apply()
            Result.failure(Data.Builder().putString("error", detail).build())
        }
    }

    private fun saveToGallery(file: File): String {
        val name = "AI_Studio_${System.currentTimeMillis()}.mp4"
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/AI Video Studio")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = applicationContext.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Не удалось создать видео в галерее")
            try {
                applicationContext.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                    ?: error("Не удалось записать видео")
                applicationContext.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                return "Movies/AI Video Studio"
            } catch (e: Exception) {
                applicationContext.contentResolver.delete(uri, null, null)
                throw e
            }
        }
        val folder = applicationContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: applicationContext.filesDir
        file.copyTo(File(folder, name), overwrite = true)
        return folder.absolutePath
    }

    private fun update(message: String, progress: Int) {
        // Throttle frequent 64 KB download callbacks to avoid flooding WorkManager.
        val now = System.currentTimeMillis()
        if (now - lastProgressUpdateMs < 750L && progress < 100) return
        lastProgressUpdateMs = now
        setProgressAsync(Data.Builder().putString("status", message).putInt("progress", progress).build())
        setForegroundAsync(foreground(message, progress)).get(10, TimeUnit.SECONDS)
    }

    private fun foreground(message: String, progress: Int): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Обработка видео", NotificationManager.IMPORTANCE_LOW))
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Shorts Cutter AI")
            .setContentText(message)
            .setProgress(100, progress, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_CLIPS = "selected_clips_json"
        const val KEY_WIDTH = "video_width"
        const val KEY_HEIGHT = "video_height"
        const val CHANNEL = "clip_pipeline_channel"
        const val NOTIFICATION_ID = 1741
    }
}
