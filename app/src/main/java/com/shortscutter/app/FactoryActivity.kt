package com.shortscutter.app

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.ViewGroup
import android.widget.*
import java.io.File
import java.util.concurrent.Executors

/**
 * Native on-device motion-video studio. No browser handoff and no paid API.
 * This first renderer creates animated text/shape scenes locally; photoreal AI
 * character generation is a separate future model integration, not implied here.
 */
class FactoryActivity : Activity() {
    private val bg = Color.rgb(13, 18, 31)
    private val panel = Color.rgb(25, 34, 52)
    private val accent = Color.rgb(91, 156, 255)
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var idea: EditText
    private lateinit var duration: Spinner
    private lateinit var style: Spinner
    private lateinit var videoFormat: Spinner
    private lateinit var status: TextView
    private lateinit var generate: Button
    private lateinit var voiceover: CheckBox
    private var selectedClipPaths: ArrayList<String>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
            setBackgroundColor(bg)
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(root) }
        root.addView(label("🎬  AI VIDEO STUDIO", 25f, Color.WHITE, true).apply { tag = "screen_title" })
        root.addView(label("Собственный движок • обработка прямо на телефоне", 14f, Color.LTGRAY))
        root.addView(space(12))
        val radar = button("📡 ТРЕНДЫ И ИДЕИ")
        radar.setOnClickListener { startActivity(android.content.Intent(this, TrendRadarActivity::class.java)) }
        root.addView(radar, params())
        root.addView(section("1. ИДЕЯ ВИДЕО"))
        idea = EditText(this).apply {
            hint = "Опиши сюжет, например: герой идёт сквозь неоновый город..."
            setHintTextColor(Color.GRAY); setTextColor(Color.WHITE); textSize = 16f
            gravity = android.view.Gravity.TOP; minLines = 5; maxLines = 8
            setPadding(dp(14), dp(12), dp(14), dp(12)); setBackgroundColor(panel)
        }
        root.addView(idea, params())
        intent.getStringExtra("trend_idea")?.let { idea.setText(it) }
        intent.getStringExtra("trend_title")?.let { root.findViewWithTag<TextView>("screen_title")?.text = "🎬  $it" }
        root.addView(section("2. ДЛИТЕЛЬНОСТЬ"))
        duration = spinner(listOf("12 секунд", "15 секунд", "20 секунд", "30 секунд", "45 секунд", "60 секунд"))
        root.addView(duration, params())
        root.addView(section("3. СТИЛЬ ДВИЖЕНИЯ"))
        style = spinner(listOf("Кинематографичный", "Неон", "Минимализм", "Энергичный"))
        root.addView(style, params())
        root.addView(section("4. ФОРМАТ ВИДЕО"))
        videoFormat = spinner(listOf("9:16 — вертикальный (TikTok / Shorts)", "16:9 — горизонтальный (YouTube)", "1:1 — квадратный"))
        root.addView(videoFormat, params())
        val spec = TextView(this).apply {
            text = "Кадрирование под выбранный формат • 720p • 24 FPS\nРендер выполняется локально. Интернет и API-ключ не нужны."
            setTextColor(Color.WHITE); textSize = 14f
            setPadding(dp(14), dp(14), dp(14), dp(14)); setBackgroundColor(panel)
        }
        root.addView(spec, params())
        val auto = button("⚡ ПОЛНЫЙ АВТОМАТ: НАЙТИ → СКАЧАТЬ → СОБРАТЬ")
        auto.setOnClickListener {
            val search = idea.text.toString().trim().lines().firstOrNull { it.isNotBlank() } ?: ""
            if (search.length < 2) { idea.error = "Сначала опиши тему ролика"; return@setOnClickListener }
            status.text = "Автоматический режим: ищу разрешённые сцены, затем скачаю и соберу ролик…"
            startActivityForResult(Intent(this, CommonsClipSearchActivity::class.java)
                .putExtra("search_query", search)
                .putExtra("auto_download", true)
                .putExtra("auto_render", true), 4102)
        }
        root.addView(auto, params())
        val footage = button("🌍 НАЙТИ РЕАЛЬНЫЕ ВИДЕО И СЦЕНЫ")
        footage.setOnClickListener {
            val search = idea.text.toString().trim().lines().firstOrNull { it.isNotBlank() } ?: ""
            startActivityForResult(Intent(this, CommonsClipSearchActivity::class.java).putExtra("search_query", search), 4102)
        }
        root.addView(footage, params())
        voiceover = CheckBox(this).apply {
            text = "Добавить дополнительную русскую озвучку (по желанию)"
            isChecked = false
            textSize = 15f
            setTextColor(Color.WHITE)
            buttonTintList = android.content.res.ColorStateList.valueOf(accent)
        }
        root.addView(voiceover, params())
        generate = button("СОЗДАТЬ ВИДЕО НА ТЕЛЕФОНЕ")
        generate.setOnClickListener { startNativeRender() }
        root.addView(generate, params())
        status = label("Готов к созданию. Видео будет сохранено в галерею.", 14f, Color.rgb(174, 205, 255))
        root.addView(status, params())
        root.addView(space(12))
        root.addView(label("Текущая версия движка создаёт анимированные сцены, движение камеры, эффекты и титры из твоего описания. Фотореалистичные AI-персонажи и генерация новых реалистичных кадров — следующий отдельный этап; сейчас они не имитируются.", 12f, Color.GRAY))
        setContentView(scroll)
    }


    @Deprecated("Legacy activity result used for compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 4102 && resultCode == Activity.RESULT_OK) {
            selectedClipPaths = data?.getStringArrayListExtra("clip_paths")
            status.text = "Выбрано реальных видео: " + (selectedClipPaths?.size ?: 0) + "."
            if (data?.getBooleanExtra("auto_render", false) == true) startNativeRender()
            else status.append(" Нажми «Создать видео».")
        }
    }

    private fun startNativeRender() {
        val text = idea.text.toString().trim()
        if (text.length < 8) { idea.error = "Опиши идею подробнее"; return }
        val seconds = duration.selectedItem.toString().substringBefore(" ").toInt().coerceIn(12, 60)
        val visualStyle = style.selectedItem.toString()
        val addVoice = voiceover.isChecked
        val clips = selectedClipPaths?.toList().orEmpty()
        val dimensions = when (videoFormat.selectedItemPosition) {
            1 -> Pair(1280, 720)
            2 -> Pair(720, 720)
            else -> Pair(720, 1280)
        }
        generate.isEnabled = false
        status.text = if (clips.isNotEmpty()) "Собираю ролик из реальных сцен…" else "Подготавливаю сцены…"
        executor.execute {
            try {
                val output = File(cacheDir, "shorts_" + System.currentTimeMillis() + ".mp4")
                if (clips.isNotEmpty()) DownloadedClipsRenderer(this).render(clips, output, dimensions.first, dimensions.second)
                else NativeVideoRenderer(this).render(text, seconds, visualStyle, output) { frame, total ->
                    runOnUiThread { status.text = "Рендер видео: ${(frame * 100 / total).coerceIn(0,100)}%" }
                }
                if (addVoice) {
                    runOnUiThread { status.text = "Создаю русскую озвучку и добавляю её в видео…" }
                    NativeSpeechNarrator(this).addRussianVoice(output, makeNarration(text, seconds))
                }
                val saved = saveToGallery(output)
                output.delete()
                runOnUiThread {
                    status.text = "ГОТОВО! Видео сохранено: $saved"
                    generate.isEnabled = true
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Ошибка рендера: ${e.message ?: "неизвестная ошибка"}"
                    generate.isEnabled = true
                }
            }
        }
    }


    private fun makeNarration(prompt: String, seconds: Int): String {
        val topic = Regex("«([^»]+)»").find(prompt)?.groupValues?.get(1)
            ?: prompt.lines().firstOrNull { it.isNotBlank() }?.take(180)
            ?: "Новая история"
        val contextLine = Regex("Текст для понимания темы:\\s*([^\\n]+)").find(prompt)?.groupValues?.get(1)?.take((seconds * 5).coerceIn(40, 260))
        return buildString {
            append("Сегодня наша история о теме: ").append(topic).append(". ")
            if (!contextLine.isNullOrBlank()) append(contextLine).append(". ")
            if (seconds >= 20) append("В этой истории важно не только то, что произошло, но и почему это произошло. Дослушай до конца — самое интересное впереди.")
        }
    }

    private fun saveToGallery(file: File): String {
        val name = "AI_Studio_${System.currentTimeMillis()}.mp4"
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/AI Video Studio")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Не удалось создать видео в галерее")
            try {
                contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                    ?: error("Не удалось записать видео")
                contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                return "Галерея → Movies → AI Video Studio"
            } catch (e: Exception) { contentResolver.delete(uri, null, null); throw e }
        }
        val folder = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
        file.copyTo(File(folder, name), overwrite = true)
        return folder.absolutePath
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

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }
}
