package com.shortscutter.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Spinner
import android.widget.ArrayAdapter
import androidx.activity.ComponentActivity

class FactoryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(28), dp(20), dp(24))
            setBackgroundColor(Color.rgb(13, 18, 31))
        }
        root.addView(TextView(this).apply {
            text = "⬇ SHORTS DOWNLOADER"
            textSize = 25f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setTypeface(null, android.graphics.Typeface.BOLD)
        }, params())
        root.addView(TextView(this).apply {
            text = "Поиск коротких видео и загрузка доступных файлов прямо на телефон"
            textSize = 15f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(20))
        }, params())
        val search = EditText(this).apply {
            hint = "Что ищем? Например: смешные животные"
            setSingleLine(true)
            textSize = 16f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(Color.rgb(31, 42, 61))
        }
        root.addView(search, params())
        root.addView(TextView(this).apply {
            text = "ФОРМАТ КАДРА"
            textSize = 13f
            setTextColor(Color.LTGRAY)
            setPadding(dp(4), dp(12), dp(4), dp(2))
        }, params())
        val ratio = Spinner(this).apply {
            adapter = ArrayAdapter(this@FactoryActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Любой формат", "9:16 — вертикальный", "16:9 — горизонтальный", "1:1 — квадратный"))
        }
        root.addView(ratio, params())
        val go = Button(this).apply {
            text = "🔎 ИСКАТЬ ВИДЕО"
            isAllCaps = false
            setOnClickListener {
                startActivity(Intent(this@FactoryActivity, CommonsClipSearchActivity::class.java)
                    .putExtra("search_query", search.text.toString().trim())
                    .putExtra("aspect_filter", when (ratio.selectedItemPosition) { 1 -> "9:16"; 2 -> "16:9"; 3 -> "1:1"; else -> "any" }))
            }
        }
        root.addView(go, params())
        root.addView(TextView(this).apply {
            text = "Внутри приложения: поиск прямых MP4/WebM в открытых видеокаталогах.\n\nОтдельными кнопками можно открыть поиск на YouTube, TikTok, VK Видео, Rutube, Дзене, Одноклассниках и Яндекс Видео.\n\nСкачивание доступно для прямых публичных видеофайлов. Если площадка не предоставляет файл напрямую, приложение откроет оригинальную страницу."
            textSize = 14f
            setTextColor(Color.rgb(190, 202, 220))
            setPadding(dp(4), dp(20), dp(4), dp(12))
        }, params())
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(root) })
    }

    private fun params() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(7); bottomMargin = dp(7) }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
