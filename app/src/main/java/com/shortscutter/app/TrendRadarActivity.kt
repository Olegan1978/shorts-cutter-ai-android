package com.shortscutter.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.widget.*
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

class TrendRadarActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var results: LinearLayout
    private lateinit var status: TextView
    private lateinit var region: Spinner
    private lateinit var category: Spinner
    private val bg = Color.rgb(13, 18, 31)
    private val panel = Color.rgb(25, 34, 52)
    private val accent = Color.rgb(91, 156, 255)
    data class Trend(val title: String, val original: String, val traffic: String, val published: String, val description: String, val source: String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(18), dp(16), dp(24)); setBackgroundColor(bg) }
        root.addView(label("📡 ПОИСК ТРЕНДОВ", 25f, Color.WHITE, true))
        root.addView(label("Тренды, новости и истории — с понятным описанием на русском", 14f, Color.LTGRAY))
        root.addView(label("ТИП КОНТЕНТА", 12f, Color.rgb(133, 184, 255), true))
        category = Spinner(this).apply {
            adapter = ArrayAdapter(this@TrendRadarActivity, android.R.layout.simple_spinner_dropdown_item, listOf("🔥 Поисковые тренды", "📰 Новости", "📖 Необычные истории"))
            setPadding(dp(8), dp(5), dp(8), dp(5))
        }
        root.addView(category, params())
        root.addView(label("РЕГИОН", 12f, Color.rgb(133, 184, 255), true))
        region = Spinner(this).apply {
            adapter = ArrayAdapter(this@TrendRadarActivity, android.R.layout.simple_spinner_dropdown_item, listOf("Россия — русский язык", "Весь мир — перевод на русский", "Нидерланды", "США", "Великобритания", "Германия", "Индия", "Япония"))
            setSelection(0); setPadding(dp(8), dp(5), dp(8), dp(5))
        }
        root.addView(region, params())
        val refresh = button("🔄 НАЙТИ СВЕЖИЕ ТЕМЫ")
        refresh.setOnClickListener { loadTrends() }
        root.addView(refresh, params())
        status = label("Ищу актуальные темы…", 13f, Color.rgb(174, 205, 255))
        root.addView(status, params())
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(results, params())
        val back = button("← НАЗАД В СТУДИЮ")
        back.setOnClickListener { finish() }
        root.addView(back, params())
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(root) })
        loadTrends()
    }

    private fun loadTrends() {
        val categoryIndex = category.selectedItemPosition
        val regionIndex = region.selectedItemPosition
        val code = when (regionIndex) { 2 -> "NL"; 3 -> "US"; 4 -> "GB"; 5 -> "DE"; 6 -> "IN"; 7 -> "JP"; else -> "RU" }
        val world = regionIndex == 1
        status.text = "Ищу ${category.selectedItem}…"
        results.removeAllViews()
        worker.execute {
            try {
                val feeds = when (categoryIndex) {
                    1 -> listOf("https://news.google.com/rss?hl=ru&gl=$code&ceid=$code:ru")
                    2 -> listOf(googleNewsSearch("необычные реальные истории"), googleNewsSearch("загадочные истории людей"), googleNewsSearch("удивительные истории из жизни"))
                    else -> listOf("https://trends.google.com/trending/rss?geo=$code")
                }
                val all = feeds.flatMap { parseFeed(download(it), if (categoryIndex == 0) "Google Trends" else "Google News") }.distinctBy { it.original.lowercase() }.take(30)
                val translated = all.map { item ->
                    val title = if (regionIndex != 0 && containsLatin(item.original)) translateToRussian(item.original) else item.original
                    item.copy(title = title)
                }
                runOnUiThread {
                    if (translated.isEmpty()) status.text = "Ничего не найдено. Попробуй обновить позже."
                    else {
                        status.text = "Найдено тем: ${translated.size}. Заголовки показаны на русском."
                        translated.forEachIndexed { index, trend -> addTrendCard(index + 1, trend) }
                    }
                }
            } catch (e: Exception) {
                val reason = e.message ?: "ошибка сети"
                runOnUiThread { status.text = "Не удалось загрузить: $reason. Проверь интернет." }
            }
        }
    }

    private fun googleNewsSearch(query: String): String {
        val encoded = URLEncoder.encode(query, "UTF-8")
        return "https://news.google.com/rss/search?q=$encoded&hl=ru&gl=RU&ceid=RU:ru"
    }

    private fun download(address: String): String {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"; connectTimeout = 15000; readTimeout = 15000
            setRequestProperty("User-Agent", "Mozilla/5.0 AIShortsStudio/2.0")
        }
        return try {
            if (connection.responseCode !in 200..299) error("HTTP ${connection.responseCode}")
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally { connection.disconnect() }
    }

    private fun parseFeed(xml: String, source: String): List<Trend> {
        val parser = Xml.newPullParser(); parser.setInput(StringReader(xml))
        val found = ArrayList<Trend>()
        var event = parser.eventType; var inItem = false; var tag = ""
        var title = ""; var published = ""; var description = ""; var traffic = ""
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> { tag = parser.name; if (tag == "item") { inItem = true; title = ""; published = ""; description = ""; traffic = "" } }
                XmlPullParser.TEXT -> if (inItem) when (tag) {
                    "title" -> title += parser.text
                    "pubDate" -> published += parser.text
                    "description" -> description += parser.text
                    "approx_traffic" -> traffic += parser.text
                }
                XmlPullParser.END_TAG -> if (parser.name == "item") {
                    if (title.isNotBlank()) {
                        val clean = stripHtml(title).substringBefore(" - ").trim()
                        found.add(Trend(clean, clean, traffic.trim(), published.trim(), stripHtml(description), source))
                    }
                    inItem = false
                }
            }
            event = parser.next()
        }
        return found
    }

    private fun translateToRussian(value: String): String = try {
        val encoded = URLEncoder.encode(value, "UTF-8")
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=ru&dt=t&q=$encoded"
        val raw = download(url)
        Regex("""\["((?:[^"\\]|\\.)*)",""").find(raw)?.groupValues?.get(1)?.let {
            org.json.JSONTokener("\"$it\"").nextValue().toString()
        } ?: value
    } catch (_: Exception) { value }

    private fun containsLatin(value: String) = value.any { it in 'A'..'Z' || it in 'a'..'z' }
    private fun stripHtml(value: String) = android.text.Html.fromHtml(value, android.text.Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()

    private fun addTrendCard(number: Int, trend: Trend) {
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(13), dp(10), dp(13), dp(10)); setBackgroundColor(panel) }
        card.addView(label("$number. ${trend.title}", 17f, Color.WHITE, true))
        if (trend.original != trend.title) card.addView(label("Оригинал: ${trend.original}", 11f, Color.LTGRAY))
        if (trend.traffic.isNotBlank()) card.addView(label("Популярность поиска: ${trend.traffic}", 12f, Color.rgb(174, 205, 255)))
        if (trend.published.isNotBlank()) card.addView(label("Дата: ${trend.published}", 11f, Color.LTGRAY))
        if (trend.description.isNotBlank()) card.addView(label(trend.description.take(420), 13f, Color.rgb(220, 228, 242)))
        card.addView(label("Источник: ${trend.source}", 10f, Color.GRAY))
        val idea = button("СОЗДАТЬ УНИКАЛЬНОЕ ВИДЕО ПО ТЕМЕ")
        idea.setOnClickListener {
            val prompt = """Создай оригинальную короткую историю на русском языке по теме: «${trend.title}».
Не копируй новостную статью и чужие ролики. Придумай собственный сценарий с конкретными сценами:
1) сильный визуальный крючок в первые секунды;
2) развитие истории с новыми действиями и сменой планов;
3) неожиданный поворот или полезный вывод в финале.
Текст для понимания темы: ${trend.description.take(700)}
Каждая сцена должна визуально отличаться от предыдущей. Используй тему как сюжет, а не как повторяющуюся надпись."""
            startActivity(Intent(this, FactoryActivity::class.java).putExtra("trend_idea", prompt).putExtra("trend_title", trend.title))
        }
        card.addView(idea, params())
        results.addView(card, params()); results.addView(space(8))
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply { text = value; textSize = size; setTextColor(color); if (bold) setTypeface(null, android.graphics.Typeface.BOLD); setPadding(0, dp(5), 0, dp(5)) }
    private fun button(value: String) = Button(this).apply {
        text = value; isAllCaps = false; textSize = 13f; setTextColor(Color.WHITE)
        setBackgroundTintList(android.content.res.ColorStateList.valueOf(accent))
    }
    private fun params() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(5); bottomMargin = dp(5) }
    private fun space(height: Int) = android.view.View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(height)) }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }
}