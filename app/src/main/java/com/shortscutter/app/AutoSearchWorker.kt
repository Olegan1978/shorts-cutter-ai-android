package com.shortscutter.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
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
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class AutoSearchWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    private val prefs = applicationContext.getSharedPreferences("auto_search_seen", Context.MODE_PRIVATE)
    private var lastNotice = 0L

    override fun doWork(): Result {
        val durationMinutes = inputData.getInt(KEY_DURATION, 120).coerceIn(30, 180)
        val maxClips = inputData.getInt(KEY_LIMIT, 0).coerceAtLeast(0)
        val width = inputData.getInt(KEY_WIDTH, 720)
        val height = inputData.getInt(KEY_HEIGHT, 1280)
        val deadline = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(durationMinutes.toLong())
        val topics = listOf(
            "nature wildlife", "extreme sports", "space rocket launch", "waterfall ocean",
            "aircraft aviation", "city night timelapse", "animals funny", "underwater",
            "volcano lightning", "mountains adventure", "technology robotics", "fireworks"
        )
        var topicIndex = 0
        var totalSaved = 0
        var emptyRounds = 0
        return try {
            setForegroundAsync(foreground("Автопоиск запущен", 0, maxClips)).get(15, TimeUnit.SECONDS)
            while (!isStopped && System.currentTimeMillis() < deadline && (maxClips == 0 || totalSaved < maxClips)) {
                val topic = topics[topicIndex % topics.size]
                topicIndex++
                notice("Ищу: $topic", totalSaved, maxClips)
                val found = try { searchCommons(topic) + searchArchive(topic) } catch (_: Exception) { emptyList() }
                val fresh = found.distinctBy { it.url }.filter { !prefs.getBoolean(key(it.url), false) }
                if (fresh.isEmpty()) {
                    emptyRounds++
                    notice("По теме «$topic» новых видео нет", totalSaved, maxClips)
                    if (emptyRounds >= topics.size) Thread.sleep(45000L)
                    continue
                }
                emptyRounds = 0
                val remaining = if (maxClips == 0) 6 else (maxClips - totalSaved).coerceAtMost(6)
                val batch = fresh.take(remaining)
                if (batch.isEmpty()) break
                val paths = ArrayList<String>()
                val credits = StringBuilder()
                try {
                    batch.forEachIndexed { index, clip ->
                        if (isStopped || System.currentTimeMillis() >= deadline) return Result.failure()
                        notice("Скачиваю ${index + 1}/${batch.size}: ${clip.title}", totalSaved, maxClips)
                        val file = download(clip, index)
                        paths.add(file.absolutePath)
                        credits.append(clip.title).append("\nАвтор: ").append(clip.author)
                            .append("\nЛицензия: ").append(clip.license)
                            .append("\nИсточник: ").append(clip.page).append("\n\n")
                        prefs.edit().putBoolean(key(clip.url), true).apply()
                        totalSaved++
                    }
                    if (paths.isNotEmpty()) {
                        val inputFiles = paths.toList()
                        val output = File(applicationContext.cacheDir, "auto_${id}_${System.currentTimeMillis()}.mp4")
                        notice("Собираю ${inputFiles.size} видео", totalSaved, maxClips)
                        DownloadedClipsRenderer(applicationContext).render(inputFiles, output, width, height)
                        val saved = saveToGallery(output)
                        output.delete()
                        File(applicationContext.filesDir, "auto_credits_${id}.txt").writeText(credits.toString())
                        notice("Сохранено: $saved", totalSaved, maxClips)
                    }
                } finally {
                    paths.forEach { File(it).delete() }
                }
            }
            notice("Автопоиск завершён. Обработано видео: $totalSaved", totalSaved, maxClips, true)
            Result.success(Data.Builder().putInt("total_saved", totalSaved).build())
        } catch (e: InterruptedException) {
            Result.failure()
        } catch (e: Exception) {
            applicationContext.getSharedPreferences("clip_pipeline", Context.MODE_PRIVATE)
                .edit().putString("last_state", "Автопоиск: ${e.message ?: e.javaClass.simpleName}").apply()
            Result.failure(Data.Builder().putString("error", e.message ?: "Ошибка автопоиска").build())
        }
    }

    private data class Found(val title: String, val url: String, val page: String, val license: String, val author: String, val size: Long)

    private fun searchCommons(term: String): List<Found> {
        val q = URLEncoder.encode(term, "UTF-8")
        val address = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrsearch=$q&gsrnamespace=6&gsrlimit=25&prop=imageinfo&iiprop=url%7Cmime%7Csize%7Cextmetadata&format=json"
        val body = getText(address)
        val pages = JSONObject(body).optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
        val out = mutableListOf<Found>()
        val keys = pages.keys()
        while (keys.hasNext()) {
            val p = pages.getJSONObject(keys.next())
            val info = p.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
            val mime = info.optString("mime")
            val size = info.optLong("size", 0L)
            val url = info.optString("url")
            if ((mime != "video/mp4" && mime != "video/webm") || size !in 1024L..(120L * 1024L * 1024L) || url.startsWith("https://") == false) continue
            val meta = info.optJSONObject("extmetadata")
            val license = clean(meta?.optJSONObject("LicenseShortName")?.optString("value") ?: "")
            if (!(license.contains("CC BY", true) || license.contains("CC0", true) || license.contains("Public domain", true))) continue
            val title = p.optString("title").removePrefix("File:")
            out.add(Found(title, url, "https://commons.wikimedia.org/wiki/" + p.optString("title").replace(' ', '_'),
                license, clean(meta?.optJSONObject("Artist")?.optString("value") ?: "Автор не указан"), size))
        }
        return out
    }

    private fun searchArchive(term: String): List<Found> {
        val q = URLEncoder.encode("($term) AND mediatype:movies", "UTF-8")
        val body = getText("https://archive.org/advancedsearch.php?q=$q&fl[]=identifier&fl[]=title&fl[]=licenseurl&rows=20&output=json")
        val docs = JSONObject(body).optJSONObject("response")?.optJSONArray("docs") ?: return emptyList()
        val out = mutableListOf<Found>()
        for (i in 0 until docs.length()) {
            if (isStopped) break
            val doc = docs.optJSONObject(i) ?: continue
            val id = doc.optString("identifier")
            if (id.isBlank()) continue
            val metaRoot = try { JSONObject(getText("https://archive.org/metadata/$id")) } catch (_: Exception) { continue }
            val meta = metaRoot.optJSONObject("metadata") ?: continue
            val license = meta.optString("licenseurl", doc.optString("licenseurl"))
            val low = license.lowercase()
            if (!(low.contains("creativecommons.org/licenses/by/") || low.contains("creativecommons.org/publicdomain") ||
                low.contains("creativecommons.org/licenses/zero/") || low.contains("public domain") || low.contains("cc0"))) continue
            val files = metaRoot.optJSONArray("files") ?: continue
            for (j in 0 until files.length()) {
                val f = files.optJSONObject(j) ?: continue
                val name = f.optString("name")
                val size = f.optString("size").toLongOrNull() ?: 0L
                if (!(name.endsWith(".mp4", true) || name.endsWith(".webm", true)) || size !in 1024L..(150L * 1024L * 1024L)) continue
                val encoded = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
                out.add(Found(doc.optString("title", id), "https://archive.org/download/$id/$encoded",
                    "https://archive.org/details/$id", license, meta.optString("creator", "Автор не указан"), size))
                break
            }
        }
        return out
    }

    private fun download(clip: Found, index: Int): File {
        val c = URL(clip.url).openConnection() as HttpURLConnection
        c.connectTimeout = 20000; c.readTimeout = 45000; c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "ShortsCutterAI/1.5")
        val ext = if (clip.url.substringBefore('?').endsWith(".webm", true)) ".webm" else ".mp4"
        val file = File(applicationContext.cacheDir, "auto_${id}_$index$ext")
        try {
            require(c.responseCode in 200..299) { "HTTP ${c.responseCode}" }
            val type = c.contentType.orEmpty().lowercase()
            require(!type.contains("text/html") && !type.contains("json")) { "Источник вернул не видео" }
            require(c.contentLengthLong <= 150L * 1024L * 1024L) { "Файл слишком большой" }
            c.inputStream.use { input -> FileOutputStream(file).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    if (isStopped) throw InterruptedException("Остановлено")
                    val n = input.read(buffer); if (n < 0) break
                    output.write(buffer, 0, n)
                }
            } }
            require(file.length() > 1024L) { "Пустой файл" }
            return file
        } catch (e: Exception) { file.delete(); throw e }
        finally { c.disconnect() }
    }

    private fun saveToGallery(file: File): String {
        val name = "AutoShorts_${System.currentTimeMillis()}.mp4"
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
                    ?: error("Не удалось записать файл")
                applicationContext.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                return "Movies/AI Video Studio/$name"
            } catch (e: Exception) { applicationContext.contentResolver.delete(uri, null, null); throw e }
        }
        val folder = applicationContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: applicationContext.filesDir
        file.copyTo(File(folder, name), true)
        return folder.absolutePath
    }

    private fun getText(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 25000
        connection.setRequestProperty("User-Agent", "ShortsCutterAI/1.5")
        return try {
            if (connection.responseCode !in 200..299) error("HTTP ${connection.responseCode}")
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun clean(value: String) = android.text.Html.fromHtml(value, android.text.Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()
    private fun key(url: String): String = "u_" + java.security.MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun notice(message: String, count: Int, limit: Int, finished: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!finished && now - lastNotice < 1000L) return
        lastNotice = now
        setProgressAsync(Data.Builder().putString("status", message).putInt("total_saved", count).build())
        setForegroundAsync(foreground(message, count, limit, finished)).get(15, TimeUnit.SECONDS)
    }

    private fun foreground(message: String, count: Int, limit: Int, finished: Boolean = false): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, "Автопоиск видео", NotificationManager.IMPORTANCE_LOW))
        val stop = Intent(applicationContext, AutoSearchStopReceiver::class.java)
        val pending = PendingIntent.getBroadcast(applicationContext, 1743, stop, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = if (limit > 0) "$message • $count/$limit" else "$message • скачано: $count"
        val builder = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Shorts Cutter AI — автопоиск")
            .setContentText(text).setOngoing(!finished).setOnlyAlertOnce(true)
        if (!finished) builder.addAction(android.R.drawable.ic_media_pause, "Остановить", pending)
        val notification = builder.build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(NOTIFICATION_ID, notification)
    }

    companion object {
        const val KEY_DURATION = "auto_duration_minutes"
        const val KEY_LIMIT = "auto_clip_limit"
        const val KEY_WIDTH = "video_width"
        const val KEY_HEIGHT = "video_height"
        const val UNIQUE_WORK = "shorts_auto_search"
        const val CHANNEL = "auto_search_channel"
        const val NOTIFICATION_ID = 1743
    }
}
