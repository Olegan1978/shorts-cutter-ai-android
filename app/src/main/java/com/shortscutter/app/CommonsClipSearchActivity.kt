package com.shortscutter.app

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import android.os.Handler
import android.os.Looper
import android.content.Intent
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.net.URLDecoder
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * Unified web video discovery. Web-platform results open at their source;
 * only reusable Creative Commons/Public Domain files are offered for download.
 */
class CommonsClipSearchActivity : Activity() {
    data class Clip(val title: String, val url: String, val page: String, val license: String, val author: String, val size: Long, val source: String = "Wikimedia Commons")
    data class WebResult(val title: String, val url: String, val source: String, val snippet: String = "")
    private val worker = Executors.newSingleThreadExecutor()
    private val clips = mutableListOf<Clip>()
    private val webResults = mutableListOf<WebResult>()
    private val selected = linkedSetOf<Int>()
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var query: EditText
    private lateinit var searchButton: Button
    private lateinit var quantity: Spinner
    private lateinit var downloadButton: Button
    private lateinit var progressText: TextView
    private lateinit var progressBar: ProgressBar
    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var downloading = false

    private val sources = listOf(
        "YouTube" to "https://www.youtube.com/results?search_query=",
        "TikTok" to "https://www.tiktok.com/search?q=",
        "VK Видео" to "https://vk.com/video?q=",
        "Rutube" to "https://rutube.ru/search/?query=",
        "Дзен" to "https://dzen.ru/search?query=",
        "Одноклассники" to "https://ok.ru/video/search?st.query=",
        "Яндекс — видео и сайты" to "https://yandex.ru/search/?text="
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(14), dp(18), dp(18))
            setBackgroundColor(Color.rgb(13, 18, 31))
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false }
        scroll.addView(root, ViewGroup.LayoutParams(-1, -2))
        root.addView(TextView(this).apply {
            text = "ПОИСК ВИДЕО В ИНТЕРНЕТЕ"
            textSize = 21f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(dp(4), dp(8), dp(4), dp(12))
        }, params())
        query = EditText(this).apply {
            setSingleLine(true)
            setText(intent.getStringExtra("search_query") ?: "")
            hint = "Например: авария, природа, экшен"
            setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY)
            textSize = 16f; setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(Color.rgb(31, 42, 61))
        }
        root.addView(query, params())
        searchButton = Button(this).apply { text = "ИСКАТЬ ВЕЗДЕ"; isAllCaps = false }
        searchButton.setOnClickListener { searchEverywhere() }
        root.addView(searchButton, params())
        root.addView(TextView(this).apply {
            text = "СКОЛЬКО РОЛИКОВ СКАЧАТЬ?"
            textSize = 13f; setTextColor(Color.rgb(133, 184, 255))
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
        }, params())
        quantity = Spinner(this).apply {
            adapter = ArrayAdapter(this@CommonsClipSearchActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("1 ролик", "2 ролика", "3 ролика", "4 ролика", "5 роликов", "6 роликов"))
            setSelection(2)
            setPadding(dp(8), dp(5), dp(8), dp(5))
            setBackgroundColor(Color.rgb(232, 238, 248))
        }
        root.addView(quantity, params())
        status = TextView(this).apply {
            setTextColor(Color.rgb(174, 205, 255)); textSize = 13f
            text = "Один запрос — поиск по YouTube, TikTok, VK, Rutube, Дзену и другим сайтам."
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }
        root.addView(status, params())
        progressText = TextView(this).apply {
            setTextColor(Color.rgb(174, 205, 255)); textSize = 12f
            gravity = Gravity.CENTER; text = "Загрузка не начата"
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        root.addView(progressText, params())
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progress = 0
        }
        root.addView(progressBar, LinearLayout.LayoutParams(-1, dp(8)).apply { topMargin = dp(3); bottomMargin = dp(8) })
        downloadButton = Button(this).apply {
            text = "⬇ СКАЧАТЬ ВЫБРАННЫЕ: 0"; isAllCaps = false
            isEnabled = false; textSize = 15f
        }
        downloadButton.setOnClickListener { downloadSelected() }
        root.addView(downloadButton, params())
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        root.addView(list, params())
        setContentView(scroll)
        if (query.text.toString().isNotBlank()) searchEverywhere()
    }

    private fun searchEverywhere() {
        val term = query.text.toString().trim()
        if (term.length < 2) { query.error = "Введи тему поиска"; return }
        searchButton.isEnabled = false
        downloadButton.isEnabled = false
        progressBar.progress = 0
        progressText.text = "Поиск источников…"
        status.text = "Готовлю поиск по видеоплощадкам…"
        list.removeAllViews()
        worker.execute {
            val encoded = URLEncoder.encode(term, "UTF-8")
            val foundWeb = sources.map { (name, baseUrl) ->
                WebResult(name, baseUrl + encoded, name)
            }
            var clipError: String? = null
            val found = mutableListOf<Clip>()
            try { found.addAll(searchCommons(term)) } catch (e: Exception) { clipError = "Wikimedia Commons: " + (e.message ?: "ошибка") }
            try { found.addAll(searchInternetArchive(term)) } catch (e: Exception) {
                clipError = (clipError?.plus("; ") ?: "") + "Internet Archive: " + (e.message ?: "ошибка")
            }
            val foundClips = found.distinctBy { it.url }
                .sortedWith(compareByDescending<Clip> { relevanceScore(term, it.title) }.thenByDescending { it.size })
                .take(40)
            runOnUiThread {
                
                clips.clear()
                clips.addAll(foundClips.distinctBy { it.url })
                selected.clear()
                foundClips.indices.take(requestedCount()).forEach { selected.add(it) }
                renderResults()
                progressText.text = "Готово к загрузке. Выбери ролики ниже."
                status.text = if (clips.isEmpty()) "Не нашёл прямых видеофайлов с подходящей лицензией. Попробуй другую формулировку." else "Найдено видеофайлов: " + clips.size + ". Отмечено: " + minOf(clips.size, requestedCount()) + "."
                if (clipError != null) status.append(" Один из каталогов временно недоступен.")
                searchButton.isEnabled = true
                if (intent.getBooleanExtra("auto_download", false)) {
                    if (clips.isNotEmpty()) {
                        progressText.text = "Автоматический режим: начинаю загрузку лучших совпадений…"
                        downloadSelected()
                    } else {
                        progressText.text = "Автоматическая сборка остановлена: нет подходящих файлов."
                    }
                } else if (clips.isNotEmpty()) {
                    status.append(" Нажми «СКАЧАТЬ ВЫБРАННЫЕ» или измени выбор.")
                }
            }
        }
    }

    private fun searchCommons(term: String): List<Clip> {
        val encoded = URLEncoder.encode(term, "UTF-8")
        val api = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrsearch=" + encoded +
            "&gsrnamespace=6&gsrlimit=30&prop=imageinfo&iiprop=url%7Cmime%7Csize%7Cextmetadata&format=json"
        val connection = URL(api).openConnection() as HttpURLConnection
        connection.connectTimeout = 12000; connection.readTimeout = 15000
        connection.setRequestProperty("User-Agent", "ShortsCutterAI/1.1 (Android app)")
        val body = connection.inputStream.bufferedReader().use { it.readText() }
        connection.disconnect()
        val pages = JSONObject(body).optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
        val found = mutableListOf<Clip>()
        val keys = pages.keys()
        while (keys.hasNext()) {
            val page = pages.getJSONObject(keys.next())
            val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
            val mime = info.optString("mime")
            val size = info.optLong("size", 0L)
            val mediaUrl = info.optString("url")
            if ((mime != "video/mp4" && mime != "video/webm") || size <= 0L || size > 120L * 1024L * 1024L || !mediaUrl.startsWith("https://")) continue
            val meta = info.optJSONObject("extmetadata")
            val license = cleanMeta(meta?.optJSONObject("LicenseShortName")?.optString("value") ?: "")
            val author = cleanMeta(meta?.optJSONObject("Artist")?.optString("value") ?: "Автор не указан")
            val reusable = license.contains("CC BY", true) || license.contains("CC0", true) ||
                license.contains("Public domain", true) || license.contains("общественное достояние", true)
            if (!reusable) continue
            val pageTitle = page.optString("title")
            val title = pageTitle.removePrefix("File:")
            val pageUrl = "https://commons.wikimedia.org/wiki/" + pageTitle.replace(' ', '_')
            found.add(Clip(title, mediaUrl, pageUrl, license, author, size))
        }
        return found
    }

    private fun searchInternetArchive(term: String): List<Clip> {
        val q = URLEncoder.encode("(" + term + ") AND mediatype:movies", "UTF-8")
        val api = "https://archive.org/advancedsearch.php?q=" + q + "&fl[]=identifier&fl[]=title&fl[]=licenseurl&rows=25&output=json"
        val body = getText(api)
        val docs = JSONObject(body).optJSONObject("response")?.optJSONArray("docs") ?: return emptyList()
        val found = mutableListOf<Clip>()
        for (i in 0 until docs.length()) {
            val doc = docs.optJSONObject(i) ?: continue
            val id = doc.optString("identifier")
            if (id.isBlank()) continue
            val metadata = try { JSONObject(getText("https://archive.org/metadata/" + id)) } catch (_: Exception) { continue }
            val meta = metadata.optJSONObject("metadata") ?: continue
            val license = meta.optString("licenseurl", doc.optString("licenseurl"))
            val lowerLicense = license.lowercase()
            if (!(lowerLicense.contains("creativecommons.org/licenses/by/") ||
                lowerLicense.contains("creativecommons.org/publicdomain") ||
                lowerLicense.contains("creativecommons.org/licenses/zero/") ||
                lowerLicense.contains("public domain") || lowerLicense.contains("cc0"))) continue
            val files = metadata.optJSONArray("files") ?: continue
            for (j in 0 until files.length()) {
                val file = files.optJSONObject(j) ?: continue
                val name = file.optString("name")
                if (!(name.endsWith(".mp4", true) || name.endsWith(".webm", true))) continue
                val size = file.optString("size").toLongOrNull() ?: 0L
                if (size !in 1024L..(150L * 1024L * 1024L)) continue
                val encoded = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
                val direct = "https://archive.org/download/" + id + "/" + encoded
                found.add(Clip(doc.optString("title", id), direct, "https://archive.org/details/" + id,
                    license, meta.optString("creator", "Автор не указан"), size, "Internet Archive"))
                break
            }
        }
        return found
    }

    private fun getText(address: String): String {
        val c = URL(address).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 25000
        c.setRequestProperty("User-Agent", "ShortsCutterAI/1.2")
        return try {
            if (c.responseCode !in 200..299) error("HTTP " + c.responseCode)
            c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun renderResults() {
        list.removeAllViews()
        if (clips.isNotEmpty()) {
            addHeading("МОЖНО СКАЧАТЬ И ИСПОЛЬЗОВАТЬ ПО ЛИЦЕНЗИИ")
            clips.forEachIndexed { index, clip ->
                val check = CheckBox(this).apply {
                    setTextColor(Color.WHITE); textSize = 13f
                    text = clip.title + "\\n" + clip.source + " • " + clip.license + " • " + (clip.size / 1024L / 1024L) + " МБ"
                    setOnCheckedChangeListener { _, checked ->
                        if (checked && selected.size < 6) selected.add(index)
                        else if (checked) { isChecked = false; Toast.makeText(this@CommonsClipSearchActivity, "Максимум 6 роликов", Toast.LENGTH_SHORT).show() }
                        else selected.remove(index)
                        if (::downloadButton.isInitialized) {
                            downloadButton.text = "СКАЧАТЬ ВЫБРАННЫЕ: " + selected.size
                            downloadButton.isEnabled = selected.isNotEmpty()
                        }
                    }
                }
                check.isChecked = selected.contains(index)
                list.addView(check, params())
                val author = TextView(this).apply {
                    text = "Автор: " + clip.author + "  •  Лицензия и источник"
                    textSize = 11f; setTextColor(Color.rgb(133, 184, 255))
                    setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(clip.page))) }
                }
                list.addView(author, params())
            }
            downloadButton.text = "⬇ СКАЧАТЬ ВЫБРАННЫЕ: " + selected.size
            downloadButton.isEnabled = selected.isNotEmpty() && !downloading
        }
    }

    private fun addHeading(value: String) {
        list.addView(TextView(this).apply {
            text = value; textSize = 13f; setTextColor(Color.rgb(133, 184, 255))
            setTypeface(null, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(8))
        }, params())
    }

    private fun relevanceScore(term: String, title: String): Int {
        val words = term.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }.distinct()
        val normalized = title.lowercase()
        return words.sumOf { word -> when {
            normalized == word -> 8
            normalized.contains(word) -> 3
            else -> 0
        } }
    }

    private fun requestedCount(): Int = if (::quantity.isInitialized) quantity.selectedItemPosition + 1 else 3

    private fun downloadSelected() {
        if (downloading) return
        if (selected.isEmpty()) { status.text = "Сначала выбери видео с разрешённой лицензией."; return }
        val chosen = selected.map { clips[it] }
        downloading = true
        downloadButton.isEnabled = false
        searchButton.isEnabled = false
        progressBar.progress = 0
        progressText.text = "Подготовка загрузки…"
        status.text = "Загружаю ${chosen.size} выбранных роликов"
        worker.execute {
            val paths = ArrayList<String>()
            val attribution = StringBuilder()
            try {
                chosen.forEachIndexed { index, clip ->
                    ui.post {
                        progressText.text = "Файл ${index + 1} из ${chosen.size}: ${clip.title}"
                        progressBar.progress = (index * 100 / chosen.size)
                        status.text = "Подключаюсь к источнику…"
                    }
                    val connection = (URL(clip.url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 20000
                        readTimeout = 45000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "ShortsCutterAI/1.3")
                        setRequestProperty("Accept", "video/mp4, video/webm, application/octet-stream, */*")
                    }
                    val ext = if (clip.url.substringBefore('?').endsWith(".webm", true)) ".webm" else ".mp4"
                    val file = File(cacheDir, "web_clip_" + System.currentTimeMillis() + "_" + index + ext)
                    try {
                        val code = connection.responseCode
                        if (code !in 200..299) error("HTTP $code")
                        val contentType = connection.contentType.orEmpty().lowercase()
                        if (contentType.contains("text/html") || contentType.contains("application/json")) error("Сервер вернул страницу вместо видео")
                        val expected = connection.contentLengthLong
                        if (expected > 150L * 1024L * 1024L) error("Файл больше лимита 150 МБ")
                        var received = 0L
                        connection.inputStream.use { input ->
                            FileOutputStream(file).use { output ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    output.write(buffer, 0, count)
                                    received += count
                                    val filePercent = if (expected > 0) (received * 100 / expected).toInt().coerceIn(0,100) else -1
                                    val totalPercent = ((index * 100) + if (filePercent >= 0) filePercent else 0) / chosen.size
                                    ui.post {
                                        progressBar.progress = totalPercent
                                        val current = "%.1f".format(received / 1024.0 / 1024.0)
                                        progressText.text = "Файл ${index + 1}/${chosen.size}: $current МБ" +
                                            if (expected > 0) " / " + "%.1f".format(expected / 1024.0 / 1024.0) + " МБ ($filePercent%)" else " (размер неизвестен)"
                                    }
                                }
                            }
                        }
                        if (received < 1024L) error("Получен пустой или слишком маленький файл")
                        if (expected > 0 && received != expected) error("Загрузка оборвалась: получено $received из $expected байт")
                        paths.add(file.absolutePath)
                        attribution.append(clip.title).append("\nАвтор: ").append(clip.author)
                            .append("\nЛицензия: ").append(clip.license).append("\nИсточник: ").append(clip.page).append("\n\n")
                    } catch (e: Exception) {
                        file.delete()
                        throw IllegalStateException("${clip.title}: ${e.message ?: "ошибка скачивания"}", e)
                    } finally {
                        connection.disconnect()
                    }
                }
                File(cacheDir, "clip_attribution.txt").writeText(attribution.toString())
                ui.post {
                    progressBar.progress = 100
                    progressText.text = "Загружено успешно: ${paths.size} из ${chosen.size}"
                    status.text = "Все ролики загружены. Передаю их в редактор…"
                    setResult(Activity.RESULT_OK, Intent().putStringArrayListExtra("clip_paths", paths)
                        .putExtra("auto_render", intent.getBooleanExtra("auto_render", false)))
                    finish()
                }
            } catch (e: Exception) {
                paths.forEach { File(it).delete() }
                ui.post {
                    progressText.text = "Загрузка не завершена"
                    status.text = "Не удалось скачать: ${e.message ?: "ошибка сети"}. Попробуй другой файл или источник."
                    downloading = false
                    searchButton.isEnabled = true
                    downloadButton.isEnabled = selected.isNotEmpty()
                }
            }
        }
    }

    private fun cleanMeta(value: String): String =
        android.text.Html.fromHtml(value, android.text.Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()
    private fun params() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = dp(5); bottomMargin = dp(5)
    }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}
