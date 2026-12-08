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
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * Unified web video discovery. Web-platform results open at their source;
 * only reusable Creative Commons/Public Domain files are offered for download.
 */
class CommonsClipSearchActivity : Activity() {
    data class Clip(val title: String, val url: String, val page: String, val license: String, val author: String, val size: Long)
    data class WebResult(val title: String, val url: String, val source: String, val snippet: String = "")
    private val worker = Executors.newSingleThreadExecutor()
    private val clips = mutableListOf<Clip>()
    private val webResults = mutableListOf<WebResult>()
    private val selected = linkedSetOf<Int>()
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var query: EditText
    private lateinit var searchButton: Button

    private val sources = listOf(
        "YouTube" to "https://www.youtube.com/results?search_query=",
        "TikTok" to "https://www.tiktok.com/search?q=",
        "VK Видео" to "https://vk.com/video?q=",
        "Rutube" to "https://rutube.ru/search/?query=",
        "Дзен" to "https://dzen.ru/search?query=",
        "Одноклассники" to "https://ok.ru/video/search?st.query=",
        "Яндекс — видео и сайты" to "https://yandex.ru/search/?text="
    )    private fun searchEverywhere() {
        val term = query.text.toString().trim()
        if (term.length < 2) { query.error = "Введи тему поиска"; return }

        searchButton.isEnabled = false
        status.text = "Готовлю поиск по видеоплощадкам…"
        list.removeAllViews()

        worker.execute {
            // These are direct platform search URLs, not scraped search-engine results.
            // They remain usable even when a search engine blocks automated requests.
            val encoded = URLEncoder.encode(term, "UTF-8")
            val foundWeb = sources.map { (name, baseUrl) ->
                WebResult(name, baseUrl + encoded, name)
            }
            var clipError: String? = null
            val foundClips = try {
                searchCommons(term)
            } catch (e: Exception) {
                clipError = e.message ?: "ошибка соединения"
                emptyList()
            }

            runOnUiThread {
                webResults.clear()
                webResults.addAll(foundWeb)
                clips.clear()
                clips.addAll(foundClips.distinctBy { it.url })
                selected.clear()
                renderResults()

                status.text = buildString {
                    append("Поиск готов: выбери площадку — откроются результаты по запросу «")
                    append(term)
                    append("».")
                    if (clips.isNotEmpty()) {
                        append(" Найдено ")
                        append(clips.size)
                        append(" видеофайлов с лицензией для скачивания.")
                    } else {
                        append(" Видео для прямого скачивания с открытой лицензией не найдено.")
                    }
                    if (clipError != null) {
                        append(" Каталог лицензированных файлов временно недоступен.")
                    }
                }
                searchButton.isEnabled = true
            }
        }
    }


