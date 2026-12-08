package com.shortscutter.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.widget.*

class FactoryActivity : Activity() {
    private val bg = Color.rgb(13, 18, 31)
    private val panel = Color.rgb(25, 34, 52)
    private val accent = Color.rgb(91, 156, 255)
    private lateinit var prompt: EditText
    private lateinit var genre: Spinner
    private lateinit var duration: Spinner
    private lateinit var style: Spinner
    private lateinit var status: TextView
    private var preparedPrompt = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
            setBackgroundColor(bg)
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(root) }
        root.addView(label("🎬  AI SHORTS FACTORY", 25f, Color.WHITE, true))
        root.addView(label("Создание коротких видео по тексту", 14f, Color.LTGRAY))
        val radarButton = button("📡 ОТКРЫТЬ TREND RADAR")
        radarButton.setOnClickListener { startActivity(android.content.Intent(this, TrendRadarActivity::class.java)) }
        root.addView(radarButton, params())
        root.addView(space(18))
        root.addView(section("1. ОПИШИ СВОЮ ИДЕЮ"))
        prompt = EditText(this).apply {
            hint = "Например: реалистичный ролик о космическом путешествии..."
            setHintTextColor(Color.GRAY); setTextColor(Color.WHITE); textSize = 16f
            gravity = android.view.Gravity.TOP; minLines = 5; maxLines = 8
            setPadding(dp(14), dp(12), dp(14), dp(12)); setBackgroundColor(panel)
        }
        root.addView(prompt, params())
        intent.getStringExtra("trend_idea")?.let { prompt.setText(it) }
        root.addView(section("2. ТЕМАТИКА"))
        genre = spinner(listOf("Автовыбор темы", "Кино и экшен", "Фантастика", "Мультфильмы", "Юмор", "Истории из жизни", "Факты и открытия", "Путешествия", "Природа и животные", "Еда", "Музыка", "Обучение", "Мотивация", "Ужасы и мистика", "Игры", "Спорт", "Реклама и бизнес"))
        root.addView(genre, params())
        root.addView(section("3. ДЛИТЕЛЬНОСТЬ"))
        duration = spinner(listOf("5 секунд", "8 секунд", "10 секунд", "12 секунд"))
        root.addView(duration, params())
        root.addView(section("4. ВИЗУАЛЬНЫЙ СТИЛЬ"))
        style = spinner(listOf("Кинематографичный реализм", "3D-анимация", "Мультфильм", "Документальный", "Фотореализм", "Аниме", "Рекламный ролик", "Фэнтези", "Неоновый / футуристический"))
        root.addView(style, params())
        val formatCard = TextView(this).apply {
            text = "ФОРМАТ  9:16  •  ВЕРТИКАЛЬНЫЙ SHORTS\nКачество: выбор в настройках генератора"
            setTextColor(Color.WHITE); textSize = 14f
            setPadding(dp(14), dp(14), dp(14), dp(14)); setBackgroundColor(panel)
        }
        root.addView(formatCard, params())
        val prepare = button("СОБРАТЬ СЦЕНАРИЙ И PROMPT")
        prepare.setOnClickListener { preparePrompt() }; root.addView(prepare, params())
        val copy = button("КОПИРОВАТЬ PROMPT")
        copy.setOnClickListener {
            if (preparedPrompt.isBlank()) preparePrompt()
            if (preparedPrompt.isNotBlank()) {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("AI Shorts prompt", preparedPrompt))
                status.text = "Промпт скопирован. Его можно вставить в выбранный генератор видео."
            }
        }
        root.addView(copy, params())
        val generate = button("ПОДКЛЮЧИТЬ ГЕНЕРАТОР ВИДЕО")
        generate.setOnClickListener {
            if (preparedPrompt.isBlank()) preparePrompt()
            if (preparedPrompt.isNotBlank()) startActivity(android.content.Intent(this, VideoGeneratorActivity::class.java)
                .putExtra("video_prompt", preparedPrompt)
                .putExtra("video_duration", duration.selectedItem.toString().substringBefore(" ").toInt()))
        }
        root.addView(generate, params())
        root.addView(section("5. БЕСПЛАТНЫЕ ОНЛАЙН-ГЕНЕРАТОРЫ"))
        root.addView(label("Кнопка скопирует готовый промпт и откроет сайт генератора.", 12f, Color.LTGRAY))
        val h3Free = button("MINIMAX H3 MAX — БЕСПЛАТНЫЕ ПОПЫТКИ")
        h3Free.setOnClickListener { openFreeGenerator("https://fal.ai/minimax-h3-max", "MiniMax H3 Max") }
        root.addView(h3Free, params())
        val wanFree = button("WAN 2.2 — БЕСПЛАТНО")
        wanFree.setOnClickListener { openFreeGenerator("https://wan2.video/", "Wan 2.2") }
        root.addView(wanFree, params())
        root.addView(label("Лимиты и очередь устанавливают сами сервисы. Генерация происходит на их сайтах.", 12f, Color.GRAY))
        status = label("Готов к созданию нового Shorts.", 14f, Color.rgb(174, 205, 255))
        root.addView(status, params())
        root.addView(space(20))
        root.addView(label("Бесплатное приложение для личного использования. Генерация видео через облачные модели может иметь отдельные тарифы.", 12f, Color.GRAY))
        setContentView(scroll)
    }

    private fun openFreeGenerator(url: String, serviceName: String) {
        if (preparedPrompt.isBlank()) preparePrompt()
        if (preparedPrompt.isBlank()) return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("AI Shorts prompt", preparedPrompt))
        status.text = "Промпт скопирован. Открыл $serviceName — вставь его в поле генерации."
        try {
            startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        } catch (_: Exception) {
            status.text = "Не удалось открыть браузер. Открой $url"
        }
    }

    private fun preparePrompt() {
        val idea = prompt.text.toString().trim()
        if (idea.length < 8) { prompt.error = "Опиши идею подробнее"; status.text = "Добавь описание будущего видео."; return }
        val genreText = genre.selectedItem.toString()
        val genrePrompt = if (genreText == "Автовыбор темы") "Choose the best fitting genre for the idea" else genreText
        val seconds = duration.selectedItem.toString()
        val visual = style.selectedItem.toString()
        preparedPrompt = """
            Create a $seconds vertical 9:16 video for YouTube Shorts and TikTok.
            Topic: $genrePrompt.
            Visual style: $visual.
            Idea: $idea

            Build a clear mini-story with a powerful opening in the first 2 seconds,
            visually interesting scene changes, expressive camera movement, detailed
            environments, coherent characters and consistent visual continuity.
            Use dynamic cinematic composition, high-quality lighting and polished editing.
            Keep the action understandable without relying on background music.
            No watermark, no logos, no random text, no subtitles unless requested.
            Output: vertical 9:16, $seconds, high visual quality.
        """.trimIndent()
        status.text = "Промпт подготовлен. Нажми «Копировать PROMPT» или нажми «Подключить генератор видео»."
    }

    private fun section(value: String) = label(value, 13f, Color.rgb(133, 184, 255), true)
    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply { text = value; textSize = size; setTextColor(color); if (bold) setTypeface(null, android.graphics.Typeface.BOLD); setPadding(0, dp(5), 0, dp(5)) }
    private fun spinner(items: List<String>) = Spinner(this).apply {
        adapter = ArrayAdapter(this@FactoryActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setPadding(dp(8), dp(5), dp(8), dp(5)); setBackgroundColor(Color.rgb(232, 238, 248))
    }
    private fun button(value: String) = Button(this).apply {
        text = value; isAllCaps = false; textSize = 14f; setTextColor(Color.WHITE)
        setBackgroundTintList(android.content.res.ColorStateList.valueOf(accent))
    }
    private fun params() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(7); bottomMargin = dp(7) }
    private fun space(height: Int) = android.view.View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(height)) }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
