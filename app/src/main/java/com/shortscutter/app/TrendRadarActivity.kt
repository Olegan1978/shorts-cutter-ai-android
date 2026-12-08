package com.shortscutter.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.widget.*
import org.xmlpull.v1.XmlPullParser
import android.util.Xml
import java.net.HttpURLConnection
import java.net.URL
import java.io.StringReader
import java.util.concurrent.Executors

class TrendRadarActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var results: LinearLayout
    private lateinit var status: TextView
    private lateinit var region: Spinner
    private val bg = Color.rgb(13, 18, 31)
    private val panel = Color.rgb(25, 34, 52)
    private val accent = Color.rgb(91, 156, 255)

    data class Trend(val title: String, val traffic: String, val published: String, val description: String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(24))
            setBackgroundColor(bg)
        }
        root.addView(label("📡 TREND RADAR", 25f, Color.WHITE, true))
        root.addView(label("Поиск тем, которые набирают популярность", 14f, Color.LTGRAY))
        root.addView(label("ИСТОЧНИК ДАННЫХ", 12f, Color.rgb(133, 184, 255), true))
        root.addView(label("Google Trends — актуальная RSS-лента поисковых трендов.", 14f, Color.WHITE))
        root.addView(label("YouTube и TikTok: подключение официальных источников/API — следующий этап. Пока их данные не подменяются выдуманными цифрами.", 12f, Color.LTGRAY))
        region = Spinner(this).apply {
            adapter = ArrayAdapter(this@TrendRadarActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("США (US)", "Нидерланды (NL)", "Великобритания (GB)", "Германия (DE)", "Франция (FR)", "Индия (IN)", "Япония (JP)", "Россия (RU)"))
            setSelection(0)
            setPadding(dp(8), dp(5), dp(8), dp(5))
        }
        root.addView(label("РЕГИОН ТРЕНДОВ", 12f, Color.rgb(133, 184, 255), true))
        root.addView(region, params())
        val refresh = button("🔄 ОБНОВИТЬ ТРЕНДЫ")
        refresh.setOnClickListener { loadTrends() }
        root.addView(refresh, params())
        status = label("Нажми «Обновить тренды», чтобы загрузить свежие темы.", 13f, Color.rgb(174, 205, 255))
        root.addView(status, params())
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(results, params())
        val back = button("← НАЗАД К СОЗДАНИЮ SHORTS")
        back.setOnClickListener { finish() }
        root.addView(back, params())
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(root) })
        loadTrends()
    }

    private fun loadTrends() {
        val code = when (region.selectedItemPosition) {
            1 -> "NL"; 2 -> "GB"; 3 -> "DE"; 4 -> "FR"; 5 -> "IN"; 6 -> "JP"; 7 -> "RU"; else -> "US"
        }
        status.text = "Загружаю свежие темы для региона $code…"
        results.removeAllViews()
        worker.execute {
            try {
                val url = URL("https://trends.google.com/trending/rss?geo=$code")
                val connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 12000
                    readTimeout = 12000
                    setRequestProperty("User-Agent", "AIShortsFactory/1.0")
                }
                val xml = try {
                    if (connection.responseCode !in 200..299) throw IllegalStateException("HTTP ${connection.responseCode}")
                    connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                } finally { connection.disconnect() }
                val trends = parseFeed(xml)
                runOnUiThread {
                    if (trends.isEmpty()) {
                        status.text = "Лента открылась, но темы не найдены. Попробуй обновить позже."
                    } else {
                        status.text = "Загружено тем: ${trends.size}. Источник: Google Trends ($code)."
                        trends.forEachIndexed { index, trend -> addTrendCard(index + 1, trend) }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Не удалось загрузить тренды: ${e.message ?: "ошибка сети"}. Проверь интернет и повтори."
                }
            }
        }
    }

    private fun parseFeed(xml: String): List<Trend> {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        val found = ArrayList<Trend>()
        var event = parser.eventType
        var inItem = false
        var tag = ""
        var title = ""
        var traffic = ""
        var published = ""
        var description = ""
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    tag = parser.name
                    if (tag == "item") {
                        inItem = true; title = ""; traffic = ""; published = ""; description = ""
                    }
                }
                XmlPullParser.TEXT -> if (inItem) {
                    when (tag) {
                        "title" -> title += parser.text
                        "pubDate" -> published += parser.text
                        "description" -> description += parser.text
                        "approx_traffic" -> traffic += parser.text
                    }
                }
                XmlPullParser.END_TAG -> if (parser.name == "item") {
                    if (title.isNotBlank()) found.add(Trend(title.trim(), traffic.trim(), published.trim(), description.trim()))
                    inItem = false
                }
            }
            event = parser.next()
        }
        return found
    }

    private fun addTrendCard(number: Int, trend: Trend) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(10), dp(13), dp(10))
            setBackgroundColor(panel)
        }
        card.addView(label("$number. ${trend.title}", 17f, Color.WHITE, true))
        if (trend.traffic.isNotBlank()) card.addView(label("Популярность поиска: ${trend.traffic}", 12f, Color.rgb(174, 205, 255)))
        if (trend.published.isNotBlank()) card.addView(label("Обновлено: ${trend.published}", 11f, Color.LTGRAY))
        val idea = button("СОЗДАТЬ ИДЕЮ SHORTS ПО ЭТОЙ ТЕМЕ")
        idea.setOnClickListener {
            val intent = Intent(this, FactoryActivity::class.java)
            intent.putExtra("trend_idea", "Create an original short video based on this currently trending topic: ${trend.title}. Find a fresh angle, a strong visual hook in the first 2 seconds, and a clear mini-story. Do not copy other creators' videos.")
            startActivity(intent)
        }
        card.addView(idea, params())
        results.addView(card, params())
        results.addView(space(8))
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value; textSize = size; setTextColor(color)
            if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, dp(5), 0, dp(5))
        }
    private fun button(value: String) = Button(this).apply {
        text = value; isAllCaps = false; textSize = 13f; setTextColor(Color.WHITE)
        setBackgroundTintList(android.content.res.ColorStateList.valueOf(accent))
    }
    private fun params() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = dp(5); bottomMargin = dp(5)
    }
    private fun space(height: Int) = android.view.View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(height)) }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }
}
