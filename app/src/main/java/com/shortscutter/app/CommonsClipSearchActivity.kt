package com.shortscutter.app

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.ViewGroup
import android.widget.*
import android.content.Intent
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

class CommonsClipSearchActivity : Activity() {
    data class Clip(val title: String, val url: String, val page: String, val license: String, val author: String, val size: Long)
    private val worker = Executors.newSingleThreadExecutor()
    private val clips = mutableListOf<Clip>()
    private val selected = linkedSetOf<Int>()
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var query: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 20, 24, 20)
            setBackgroundColor(Color.rgb(13, 18, 31))
        }
        query = EditText(this).apply {
            setSingleLine(true)
            setText(intent.getStringExtra("search_query") ?: "")
            hint = "Например: city night, people walking"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
        }
        root.addView(query, params())
        val search = Button(this).apply { text = "НАЙТИ РЕАЛЬНЫЕ ВИДЕО" }
        search.setOnClickListener { searchClips() }
        root.addView(search, params())
        status = TextView(this).apply { setTextColor(Color.rgb(174, 205, 255)); text = "Поиск по Wikimedia Commons. Используй ролики с лицензией, разрешающей повторное использование." }
        root.addView(status, params())
        val scroll = ScrollView(this)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val download = Button(this).apply { text = "СКАЧАТЬ ВЫБРАННЫЕ ФРАГМЕНТЫ" }
        download.setOnClickListener { downloadSelected() }
        root.addView(download, params())
        setContentView(root)
        if (query.text.toString().isNotBlank()) searchClips()
    }

    private fun searchClips() {
        val term = query.text.toString().trim()
        if (term.length < 2) { query.error = "Введи тему поиска"; return }
        status.text = "Ищу видеоматериалы…"
        worker.execute {
            try {
                val encoded = URLEncoder.encode("filetype:video " + term, "UTF-8")
                val api = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrsearch=" + encoded +
                    "&gsrnamespace=6&gsrlimit=30&prop=imageinfo&iiprop=url%7Cmime%7Csize%7Cextmetadata&format=json"
                val connection = URL(api).openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 20000
                connection.setRequestProperty("User-Agent", "ShortsCutterAI/1.0 (Android app)")
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()
                val pages = JSONObject(body).optJSONObject("query")?.optJSONObject("pages")
                val found = mutableListOf<Clip>()
                if (pages != null) {
                    val keys = pages.keys()
                    while (keys.hasNext()) {
                        val page = pages.getJSONObject(keys.next())
                        val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
                        val mime = info.optString("mime")
                        val size = info.optLong("size", 0L)
                        val mediaUrl = info.optString("url")
                        if ((mime != "video/mp4" && mime != "video/webm") || size <= 0L || size > 120L * 1024L * 1024L || !mediaUrl.startsWith("https://")) continue
                        val meta = info.optJSONObject("extmetadata")
                        val license = cleanMeta(meta?.optJSONObject("LicenseShortName")?.optString("value") ?: "Лицензия не указана")
                        val author = cleanMeta(meta?.optJSONObject("Artist")?.optString("value") ?: "Автор не указан")
                        val reusable = license.contains("CC BY", true) || license.contains("CC0", true) || license.contains("Public domain", true) || license.contains("общественное достояние", true)
                        if (!reusable) continue
                        val title = page.optString("title").removePrefix("File:")
                        val pageUrl = "https://commons.wikimedia.org/wiki/" + URLEncoder.encode(page.optString("title").replace(' ', '_'), "UTF-8")
                        found.add(Clip(title, mediaUrl, pageUrl, license, author, size))
                    }
                }
                runOnUiThread {
                    clips.clear()
                    clips.addAll(found)
                    selected.clear()
                    renderResults()
                    status.text = if (found.isEmpty()) "Подходящих видео не найдено. Попробуй другой запрос на английском." else "Найдено видео: " + found.size + ". Выбери до 6 фрагментов."
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Ошибка поиска: " + (e.message ?: "нет соединения") }
            }
        }
    }

    private fun renderResults() {
        list.removeAllViews()
        clips.forEachIndexed { index, clip ->
            val check = CheckBox(this).apply {
                setTextColor(Color.WHITE)
                textSize = 14f
                text = clip.title + "\nЛицензия: " + clip.license + "\nАвтор: " + clip.author +
                    "\nРазмер: " + (clip.size / 1024L / 1024L) + " МБ"
                setOnCheckedChangeListener { _, checked ->
                    if (checked && selected.size < 6) selected.add(index)
                    else if (checked) { isChecked = false; Toast.makeText(this@CommonsClipSearchActivity, "Можно выбрать не более 6 роликов", Toast.LENGTH_SHORT).show() }
                    else selected.remove(index)
                }
            }
            list.addView(check, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 14 })
            val link = TextView(this).apply {
                text = "Страница файла и условия лицензии: " + clip.page
                setTextColor(Color.rgb(133, 184, 255))
                textSize = 11f
                setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(clip.page))) }
            }
            list.addView(link)
        }
    }

    private fun downloadSelected() {
        if (selected.isEmpty()) { status.text = "Сначала выбери хотя бы один ролик."; return }
        val chosen = selected.map { clips[it] }
        status.text = "Загружаю выбранные фрагменты…"
        worker.execute {
            try {
                val paths = ArrayList<String>()
                val attribution = StringBuilder()
                chosen.forEachIndexed { index, clip ->
                    val connection = URL(clip.url).openConnection() as HttpURLConnection
                    connection.connectTimeout = 20000
                    connection.readTimeout = 30000
                    connection.setRequestProperty("User-Agent", "ShortsCutterAI/1.0")
                    val file = File(cacheDir, "commons_clip_" + System.currentTimeMillis() + "_" + index + ".mp4")
                    connection.inputStream.use { input -> FileOutputStream(file).use { output -> input.copyTo(output) } }
                    connection.disconnect()
                    if (file.length() < 1024L) { file.delete(); error("Файл слишком мал или повреждён: " + clip.title) }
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

    private fun cleanMeta(value: String): String = android.text.Html.fromHtml(value, android.text.Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()
    private fun params() = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8; bottomMargin = 8 }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}
