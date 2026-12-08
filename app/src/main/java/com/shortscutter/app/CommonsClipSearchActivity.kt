package com.shortscutter.app

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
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
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        root.addView(list, params())
        setContentView(scroll)
        if (query.text.toString().isNotBlank()) searchEverywhere()
    }

    private fun searchEverywhere() {
        val term = query.text.toString().trim()
        if (term.length < 2) { query.error = "Введи тему поиска"; return }
        searchButton.isEnabled = false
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
            val foundClips = found.distinctBy { it.url }.sortedBy { it.size }.take(40)
            runOnUiThread {
                
                clips.clear()
                clips.addAll(foundClips.distinctBy { it.url })
                selected.clear()
                foundClips.indices.take(requestedCount()).forEach { selected.add(it) }
                renderResults()
                status.text = if (clips.isEmpty()) "Не нашёл прямых видеофайлов с подходящей лицензией. Попробуй другую формулировку." else "Найдено видеофайлов: " + clips.size + ". Автоматически отмечено: " + minOf(clips.size, requestedCount()) + ". Измени выбор и нажми «СКАЧАТЬ ВЫБРАННЫЕ»."
                if (clipError != null) status.append(" Каталог временно недоступен.")
                searchButton.isEnabled = true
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
            downloadButton = Button(this).apply { text = "СКАЧАТЬ ВЫБРАННЫЕ: " + selected.size; isAllCaps = false }
            downloadButton.setOnClickListener { downloadSelected() }
            list.addView(downloadButton, params())
        }
    }

    private fun addHeading(value: String) {
        list.addView(TextView(this).apply {
            text = value; textSize = 13f; setTextColor(Color.rgb(133, 184, 255))
            setTypeface(null, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(8))
        }, params())
    }

    private fun requestedCount(): Int = if (::quantity.isInitialized) quantity.selectedItemPosition + 1 else 3

    private fun downloadSelected() {
        if (selected.isEmpty()) { status.text = "Сначала выбери видео с разрешённой лицензией."; return }
        val chosen = selected.map { clips[it] }
        status.text = "Загружаю выбранные видео…"
        worker.execute {
            try {
                val paths = ArrayList<String>()
                val attribution = StringBuilder()
                chosen.forEachIndexed { index, clip ->
                    val connection = URL(clip.url).openConnection() as HttpURLConnection
                    connection.connectTimeout = 20000; connection.readTimeout = 30000
                    connection.setRequestProperty("User-Agent", "ShortsCutterAI/1.1")
                    val ext = if (clip.url.substringBefore('?').endsWith(".webm", true)) ".webm" else ".mp4"
                    val file = File(cacheDir, "web_clip_" + System.currentTimeMillis() + "_" + index + ext)
                    connection.inputStream.use { input -> FileOutputStream(file).use { output -> input.copyTo(output) } }
                    connection.disconnect()
                    if (file.length() < 1024L) { file.delete(); error("Файл повреждён: " + clip.title) }
                    paths.add(file.absolutePath)
                    attribution.append(clip.title).append("\nАвтор: ").append(clip.author)
                        .append("\nЛицензия: ").append(clip.license).append("\nИсточник: ").append(clip.page).append("\n\n")
                }
                File(cacheDir, "clip_attribution.txt").writeText(attribution.toString())
                runOnUiThread {
                    setResult(Activity.RESULT_OK, Intent().putStringArrayListExtra("clip_paths", paths))
                    finish()
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Не удалось скачать видео: " + (e.message ?: "ошибка загрузки") }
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
