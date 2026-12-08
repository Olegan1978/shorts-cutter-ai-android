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
    data class Clip(val title: String, val url: String, val page: String, val license: String, val author: String, val size: Long)
    data class WebResult(val title: String, val url: String, val source: String, val snippet: String)
    private val worker = Executors.newSingleThreadExecutor()
    private val clips = mutableListOf<Clip>()
    private val webResults = mutableListOf<WebResult>()
    private val selected = linkedSetOf<Int>()
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var query: EditText
    private lateinit var searchButton: Button

    private val sources = listOf(
        "YouTube" to "youtube.com",
        "TikTok" to "tiktok.com",
        "VK Видео" to "vk.com/video",
        "Rutube" to "rutube.ru",
        "Дзен" to "dzen.ru",
        "Одноклассники" to "ok.ru/video",
        "Любые сайты" to ""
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
        scroll.addView(root, ScrollView.LayoutParams(-1, -2))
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
        status.text = "Ищу по видеоплощадкам и русскоязычным сайтам…"
        list.removeAllViews()
        worker.execute {
            val foundWeb = mutableListOf<WebResult>()
            val foundClips = mutableListOf<Clip>()
            var failures = 0
            sources.forEach { (name, domain) ->
                try {
                    val q = if (domain.isBlank()) term else "$term site:$domain"
                    foundWeb.addAll(searchDuckDuckGo(q, name).take(6))
                } catch (_: Exception) { failures++ }
            }
            try { foundClips.addAll(searchCommons(term)) } catch (_: Exception) { failures++ }
            runOnUiThread {
                webResults.clear(); webResults.addAll(foundWeb.distinctBy { it.url })
                clips.clear(); clips.addAll(foundClips.distinctBy { it.url })
                selected.clear()
                renderResults()
                val total = webResults.size + clips.size
                status.text = if (total == 0) {
                    "Ничего не найдено. Попробуй другую формулировку или более короткий запрос."
                } else {
                    "Найдено результатов: $total. Ссылки открывают оригинальные ролики. Для монтажа доступны только видео с разрешённой лицензией." +
                        if (failures > 0) " Некоторые площадки не ответили." else ""
                }
                searchButton.isEnabled = true
            }
        }
    }

    private fun searchDuckDuckGo(term: String, source: String): List<WebResult> {
        val encoded = URLEncoder.encode(term, "UTF-8")
        val connection = URL("https://html.duckduckgo.com/html/?q=$encoded").openConnection() as HttpURLConnection
        connection.connectTimeout = 10000; connection.readTimeout = 12000
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
        val html = connection.inputStream.bufferedReader().use { it.readText() }
        connection.disconnect()
        val pattern = Regex("""<a(?=[^>]*class=["'][^"']*result__a[^"']*["'])(?=[^>]*href=["']([^"']+)["'])[^>]*>(.*?)</a>""", RegexOption.IGNORE_CASE)
        return pattern.findAll(html).mapNotNull { match ->
            val rawUrl = match.groupValues[1].replace("&amp;", "&")
            val target = if (rawUrl.contains("uddg=")) {
                val value = Regex("[?&]uddg=([^&]+)").find(rawUrl)?.groupValues?.get(1) ?: rawUrl
                try { URLDecoder.decode(value, "UTF-8") } catch (_: Exception) { rawUrl }
            } else rawUrl
            if (!target.startsWith("http")) return@mapNotNull null
            val title = android.text.Html.fromHtml(match.groupValues[2].replace(Regex("<.*?>"), ""), android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
            if (title.isBlank()) null else WebResult(title, target, source, "")
        }.toList()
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

    private fun renderResults() {
        list.removeAllViews()
        if (webResults.isNotEmpty()) {
            addHeading("ВИДЕОПЛОЩАДКИ И РУССКОЯЗЫЧНЫЕ САЙТЫ")
            webResults.forEach { item ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    setBackgroundColor(Color.rgb(25, 34, 52))
                }
                card.addView(TextView(this).apply {
                    text = item.title; textSize = 15f; setTextColor(Color.WHITE)
                    setTypeface(null, android.graphics.Typeface.BOLD)
                })
                card.addView(TextView(this).apply {
                    text = item.source + "  •  Открыть оригинал"
                    textSize = 12f; setTextColor(Color.rgb(133, 184, 255))
                    setPadding(0, dp(5), 0, 0)
                })
                card.setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(item.url))) }
                list.addView(card, params())
            }
        }
        if (clips.isNotEmpty()) {
            addHeading("МОЖНО СКАЧАТЬ И ИСПОЛЬЗОВАТЬ ПО ЛИЦЕНЗИИ")
            clips.forEachIndexed { index, clip ->
                val check = CheckBox(this).apply {
                    setTextColor(Color.WHITE); textSize = 13f
                    text = clip.title + "\n" + clip.license + " • " + (clip.size / 1024L / 1024L) + " МБ"
                    setOnCheckedChangeListener { _, checked ->
                        if (checked && selected.size < 6) selected.add(index)
                        else if (checked) { isChecked = false; Toast.makeText(this@CommonsClipSearchActivity, "Максимум 6 роликов", Toast.LENGTH_SHORT).show() }
                        else selected.remove(index)
                    }
                }
                list.addView(check, params())
                val author = TextView(this).apply {
                    text = "Автор: " + clip.author + "  •  Лицензия и источник"
                    textSize = 11f; setTextColor(Color.rgb(133, 184, 255))
                    setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(clip.page))) }
                }
                list.addView(author, params())
            }
            val download = Button(this).apply { text = "СКАЧАТЬ ВЫБРАННЫЕ ВИДЕО"; isAllCaps = false }
            download.setOnClickListener { downloadSelected() }
            list.addView(download, params())
        }
    }

    private fun addHeading(value: String) {
        list.addView(TextView(this).apply {
            text = value; textSize = 13f; setTextColor(Color.rgb(133, 184, 255))
            setTypeface(null, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(8))
        }, params())
    }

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
