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
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

/**
 * Unified web video discovery. Web-platform results open at their source;
 * direct public video files are offered for download; platform searches open in their official pages.
 */
class CommonsClipSearchActivity : Activity() {
    data class Clip(val title: String, val url: String, val page: String, val license: String, val author: String, val size: Long, val source: String = "Wikimedia Commons", val width: Int = 0, val height: Int = 0)
    data class WebResult(val title: String, val url: String, val source: String, val snippet: String = "")
    private val worker = Executors.newSingleThreadExecutor()
    private val clips = mutableListOf<Clip>()
    private val webResults = mutableListOf<WebResult>()
    private val selected = linkedSetOf<Int>()
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var query: EditText
    private lateinit var searchButton: Button
    private lateinit var downloadButton: Button
    private lateinit var progressText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var apiKeyButton: Button
    private lateinit var qualitySpinner: Spinner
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
        root.addView(TextView(this).apply {
            text = "КАЧЕСТВО ВИДЕО"
            textSize = 13f; setTextColor(Color.LTGRAY); setPadding(dp(4), dp(10), dp(4), dp(2))
        }, params())
        qualitySpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@CommonsClipSearchActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Автоматически — 720p", "360p", "480p", "720p", "1080p", "Максимальное"))
        }
        root.addView(qualitySpinner, params())
        apiKeyButton = Button(this).apply {
            text = if (savedPixabayKey().isBlank()) "Подключить поиск Pixabay (нужен API-ключ)" else "Pixabay подключён • изменить ключ"
            isAllCaps = false
            setOnClickListener { showPixabayKeyDialog() }
        }
        root.addView(apiKeyButton, params())
        searchButton = Button(this).apply { text = "ИСКАТЬ В ПОДКЛЮЧЁННЫХ ИСТОЧНИКАХ"; isAllCaps = false }
        searchButton.setOnClickListener { searchEverywhere() }
        root.addView(searchButton, params())
        status = TextView(this).apply {
            setTextColor(Color.rgb(174, 205, 255)); textSize = 13f
            text = "Поиск по подключённым видеокаталогам. Подключи Pixabay API, чтобы получать ролики прямо здесь."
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
        status.text = "Ищу в подключённых видеокаталогах…"
        list.removeAllViews()

        try {
            worker.execute {
                try {
                    val found = mutableListOf<Clip>()
                    var clipError: String? = null

                    val key = savedPixabayKey()
                    if (key.isNotBlank()) {
                        try { found.addAll(searchPixabay(term, key)) }
                        catch (e: Exception) { clipError = "Pixabay: " + (e.message ?: "ошибка") }
                    }

                    // Каталоги с прямыми файлами ищутся независимо: сбой одного источника
                    // не должен закрывать экран поиска или мешать второму.
                    try { found.addAll(searchCommons(term)) }
                    catch (e: Exception) { clipError = "Wikimedia Commons: " + (e.message ?: "ошибка") }

                    try { found.addAll(searchInternetArchive(term)) }
                    catch (e: Exception) {
                        clipError = (clipError?.plus("; ") ?: "") + "Internet Archive: " + (e.message ?: "ошибка")
                    }

                    val aspect = intent.getStringExtra("aspect_filter") ?: "any"
                    val foundClips = found.distinctBy { it.url }
                        .filter { clip -> aspect == "any" || clip.width <= 0 || clip.height <= 0 || matchesAspect(clip.width, clip.height, aspect) }
                        .sortedWith(compareByDescending<Clip> { relevanceScore(term, it.title) }.thenByDescending { it.size })
                        .take(40)

                    ui.post {
                        if (isFinishing || isDestroyed) return@post
                        try {
                            clips.clear()
                            clips.addAll(foundClips)
                            selected.clear()
                            renderResults()
                            progressText.text = "Готово к загрузке. Выбери ролики ниже."
                            status.text = if (clips.isEmpty())
                                "Видео не найдены. Подключи Pixabay API или попробуй другой запрос."
                            else "Найдено видеофайлов: ${clips.size}. Отмечено: ${selected.size}."
                            if (clipError != null) status.append(" Один из каталогов временно недоступен.")
                            searchButton.isEnabled = true

                            if (clips.isNotEmpty()) {
                                status.append(" Отметь нужные ролики и нажми «СКАЧАТЬ ВЫБРАННЫЕ».")
                            }
                        } catch (e: Exception) {
                            searchButton.isEnabled = true
                            downloadButton.isEnabled = false
                            status.text = "Не удалось показать результаты поиска: ${e.message ?: e.javaClass.simpleName}"
                            progressText.text = "Поиск завершён с ошибкой отображения. Попробуй ещё раз."
                        }
                    }
                } catch (e: Exception) {
                    ui.post {
                        if (isFinishing || isDestroyed) return@post
                        searchButton.isEnabled = true
                        downloadButton.isEnabled = false
                        status.text = "Ошибка поиска: ${e.message ?: e.javaClass.simpleName}"
                        progressText.text = "Поиск не завершён. Проверь интернет и повтори запрос."
                    }
                }
            }
        } catch (e: Exception) {
            searchButton.isEnabled = true
            status.text = "Не удалось запустить поиск: ${e.message ?: e.javaClass.simpleName}"
            progressText.text = "Попробуй повторить поиск."
        }
    }

    private fun savedPixabayKey(): String =
        getSharedPreferences("video_sources", MODE_PRIVATE).getString("pixabay_api_key", "")?.trim().orEmpty()

    private fun showPixabayKeyDialog() {
        val field = EditText(this).apply {
            hint = "Вставь личный Pixabay API key"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(savedPixabayKey())
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Подключение Pixabay")
            .setMessage("Получить ключ можно в личном кабинете Pixabay → API. Ключ хранится только на этом телефоне. Не публикуй его в GitHub.")
            .setView(field)
            .setPositiveButton("Сохранить") { _, _ ->
                val key = field.text.toString().trim()
                if (key.isBlank()) {
                    getSharedPreferences("video_sources", MODE_PRIVATE).edit().remove("pixabay_api_key").apply()
                    apiKeyButton.text = "Подключить поиск Pixabay (нужен API-ключ)"
                } else {
                    getSharedPreferences("video_sources", MODE_PRIVATE).edit().putString("pixabay_api_key", key).apply()
                    apiKeyButton.text = "Pixabay подключён • изменить ключ"
                    Toast.makeText(this, "Ключ сохранён на телефоне", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun searchPixabay(term: String, key: String): List<Clip> {
        val params = "key=" + URLEncoder.encode(key, "UTF-8") +
            "&q=" + URLEncoder.encode(term.take(100), "UTF-8") +
            "&lang=ru&safesearch=true&per_page=40&order=popular"
        val body = getText("https://pixabay.com/api/videos/?$params")
        val root = JSONObject(body)
        val hits = root.optJSONArray("hits") ?: return emptyList()
        val wanted = when (qualitySpinner.selectedItemPosition) {
            1 -> 360
            2 -> 480
            3 -> 720
            4 -> 1080
            else -> 720
        }
        val qualityOrder = when (qualitySpinner.selectedItemPosition) {
            5 -> listOf("large", "medium", "small", "tiny")
            1, 2 -> listOf("tiny", "small", "medium", "large")
            4 -> listOf("large", "medium", "small", "tiny")
            else -> listOf("medium", "large", "small", "tiny")
        }
        val result = mutableListOf<Clip>()
        for (i in 0 until hits.length()) {
            val hit = hits.optJSONObject(i) ?: continue
            val variants = hit.optJSONObject("videos") ?: continue
            var chosen: JSONObject? = null
            for (name in qualityOrder) {
                val v = variants.optJSONObject(name) ?: continue
                val url = v.optString("url")
                if (url.startsWith("https://") && v.optLong("size", 0L) > 0L) {
                    if (chosen == null) chosen = v
                    if (qualitySpinner.selectedItemPosition == 5 ||
                        (v.optInt("height", 0) >= wanted && wanted > 0) ||
                        (qualitySpinner.selectedItemPosition in 1..2 && v.optInt("height", 0) <= wanted)) {
                        chosen = v
                        break
                    }
                }
            }
            val v = chosen ?: continue
            val mediaUrl = v.optString("url")
            if (!mediaUrl.startsWith("https://")) continue
            result.add(Clip(
                title = hit.optString("tags", "Pixabay video"),
                url = mediaUrl,
                page = hit.optString("pageURL", "https://pixabay.com/videos/"),
                license = "Pixabay Content License",
                author = hit.optString("user", "Pixabay contributor"),
                size = v.optLong("size", 0L),
                source = "Pixabay",
                width = v.optInt("width", 0),
                height = v.optInt("height", 0)
            ))
        }
        return result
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
            // No license-based filtering in the app's discovery list.
            val pageTitle = page.optString("title")
            val title = pageTitle.removePrefix("File:")
            val pageUrl = "https://commons.wikimedia.org/wiki/" + pageTitle.replace(' ', '_')
            found.add(Clip(title, mediaUrl, pageUrl, license, author, size, "Wikimedia Commons", info.optInt("width", 0), info.optInt("height", 0)))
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
            // Keep searchable archive entries regardless of the metadata license field.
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
                    license, meta.optString("creator", "Автор не указан"), size, "Internet Archive", file.optString("width").toIntOrNull() ?: 0, file.optString("height").toIntOrNull() ?: 0))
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
            addHeading("ПРЯМЫЕ ВИДЕОФАЙЛЫ ДЛЯ ЗАГРУЗКИ")
            clips.forEachIndexed { index, clip ->
                val check = CheckBox(this).apply {
                    setTextColor(Color.WHITE); textSize = 13f
                    text = clip.title + "\\n" + clip.source + " • " + clip.license + " • " + (clip.size / 1024L / 1024L) + " МБ" + if (clip.width > 0 && clip.height > 0) " • ${clip.width}×${clip.height}" else " • формат неизвестен"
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
                    text = "Источник: " + clip.source + "  •  Открыть оригинал"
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

    private fun matchesAspect(width: Int, height: Int, aspect: String): Boolean {
        if (width <= 0 || height <= 0) return false
        val ratio = width.toDouble() / height.toDouble()
        val target = when (aspect) { "9:16" -> 9.0 / 16.0; "16:9" -> 16.0 / 9.0; "1:1" -> 1.0; else -> return true }
        return kotlin.math.abs(ratio - target) <= target * 0.12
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

    private fun downloadSelected() {
        if (downloading) return
        if (selected.isEmpty()) { status.text = "Сначала отметь видео для загрузки."; return }
        val chosen = selected.map { clips[it] }
        val json = org.json.JSONArray()
        chosen.forEach { clip ->
            json.put(org.json.JSONObject().apply {
                put("title", clip.title)
                put("url", clip.url)
                put("page", clip.page)
                put("license", clip.license)
                put("author", clip.author)
                put("size", clip.size)
                put("source", clip.source)
            })
        }
        val width = intent.getIntExtra("video_width", 720)
        val height = intent.getIntExtra("video_height", 1280)
        val data = Data.Builder()
            .putString(ClipPipelineWorker.KEY_CLIPS, json.toString())
            .putInt(ClipPipelineWorker.KEY_WIDTH, width)
            .putInt(ClipPipelineWorker.KEY_HEIGHT, height)
            .build()
        val request = OneTimeWorkRequestBuilder<ClipPipelineWorker>()
            .setInputData(data)
            .addTag("shorts_clip_pipeline")
            .build()
        WorkManager.getInstance(applicationContext).enqueue(request)
        downloading = true
        downloadButton.isEnabled = false
        searchButton.isEnabled = false
        progressText.text = "Фоновая загрузка запущена"
        status.text = "Загружаю и собираю выбранные ролики в фоне. Можно перейти на другой экран или свернуть приложение — следи за уведомлением."
        setResult(Activity.RESULT_OK, Intent().putExtra("background_work", true))
        finish()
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
