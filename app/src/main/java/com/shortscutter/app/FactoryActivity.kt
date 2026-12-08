package com.shortscutter.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.widget.*
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder

/**
 * Native on-device motion-video studio. No browser handoff and no paid API.
 * This first renderer creates animated text/shape scenes locally; photoreal AI
 * character generation is a separate future model integration, not implied here.
 */
class FactoryActivity : androidx.activity.ComponentActivity() {
    private val bg = Color.rgb(13, 18, 31)
    private val panel = Color.rgb(25, 34, 52)
    private val accent = Color.rgb(91, 156, 255)
    private lateinit var idea: EditText
    private lateinit var videoFormat: Spinner
    private lateinit var status: TextView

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
        root.addView(section("2. ФОРМАТ ГОТОВОГО ВИДЕО"))
        videoFormat = spinner(listOf("9:16 — вертикальный (TikTok / Shorts)", "16:9 — горизонтальный (YouTube)", "1:1 — квадратный"))
        root.addView(videoFormat, params())
        val spec = TextView(this).apply {
            text = "Кадрирование под выбранный формат • 720p • 24 FPS\nРендер выполняется локально. Интернет и API-ключ не нужны."
            setTextColor(Color.WHITE); textSize = 14f
            setPadding(dp(14), dp(14), dp(14), dp(14)); setBackgroundColor(panel)
        }
        root.addView(spec, params())
        root.addView(section("3. НОЧНОЙ АВТОПОИСК ПО ТАЙМЕРУ"))
        root.addView(label("Ищет разные популярные темы, скачивает только открытые видео с подходящей лицензией и собирает их в галерею.", 13f, Color.LTGRAY))
        val duration = spinner(listOf("30 минут", "1 час", "2 часа", "3 часа"))
        duration.setSelection(2)
        root.addView(label("ВРЕМЯ РАБОТЫ", 12f, Color.rgb(133, 184, 255), true))
        root.addView(duration, params())
        val limit = spinner(listOf("Без ограничения — до конца таймера", "20 видео", "50 видео"))
        root.addView(label("ЛИМИТ ЗАГРУЗКИ", 12f, Color.rgb(133, 184, 255), true))
        root.addView(limit, params())
        val autoStart = button("🌙 ЗАПУСТИТЬ АВТОПОИСК")
        autoStart.setOnClickListener {
            val minutes = when (duration.selectedItemPosition) { 0 -> 30; 1 -> 60; 3 -> 180; else -> 120 }
            val maxClips = when (limit.selectedItemPosition) { 1 -> 20; 2 -> 50; else -> 0 }
            val data = Data.Builder().putInt(AutoSearchWorker.KEY_DURATION, minutes).putInt(AutoSearchWorker.KEY_LIMIT, maxClips)
                .putInt(AutoSearchWorker.KEY_WIDTH, selectedDimensions().first).putInt(AutoSearchWorker.KEY_HEIGHT, selectedDimensions().second).build()
            val request = OneTimeWorkRequestBuilder<AutoSearchWorker>().setInputData(data).addTag(AutoSearchWorker.UNIQUE_WORK).build()
            WorkManager.getInstance(applicationContext).enqueueUniqueWork(AutoSearchWorker.UNIQUE_WORK, ExistingWorkPolicy.REPLACE, request)
            status.text = "Автопоиск запущен на $minutes мин. Можно свернуть приложение. Следи за уведомлением."
        }
        root.addView(autoStart, params())
        val autoStop = button("⏹ ОСТАНОВИТЬ АВТОПОИСК")
        autoStop.setOnClickListener {
            WorkManager.getInstance(applicationContext).cancelUniqueWork(AutoSearchWorker.UNIQUE_WORK)
            status.text = "Отправлена команда остановки автопоиска."
        }
        root.addView(autoStop, params())
        val footage = button("🌍 НАЙТИ РЕАЛЬНЫЕ ВИДЕО И СЦЕНЫ")
        footage.setOnClickListener {
            val search = idea.text.toString().trim().lines().firstOrNull { it.isNotBlank() } ?: ""
            startActivityForResult(Intent(this, CommonsClipSearchActivity::class.java)
                .putExtra("search_query", search)
                .putExtra("video_width", selectedDimensions().first)
                .putExtra("video_height", selectedDimensions().second), 4102)
        }
        root.addView(footage, params())
        status = label("Готов к созданию. Видео будет сохранено в галерею.", 14f, Color.rgb(174, 205, 255))
        root.addView(status, params())
        root.addView(space(12))
        setContentView(scroll)
        observeBackgroundWork()
    }


    @Deprecated("Legacy activity result used for compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 4102 && resultCode == Activity.RESULT_OK &&
            data?.getBooleanExtra("background_work", false) == true) {
            status.text = "Загрузка и сборка запущены в фоне. Можно переходить на другие экраны или свернуть приложение. Ход работы виден в уведомлении."
        }
    }

    private fun selectedDimensions(): Pair<Int, Int> = when (videoFormat.selectedItemPosition) {
        1 -> Pair(1280, 720)
        2 -> Pair(720, 720)
        else -> Pair(720, 1280)
    }

    private fun observeBackgroundWork() {
        // A WorkManager initialization problem must never prevent the studio screen from opening.
        try {
            WorkManager.getInstance(applicationContext)
                .getWorkInfosForUniqueWorkLiveData(AutoSearchWorker.UNIQUE_WORK)
                .observe(this) { infos ->
                    val autoWork = infos.firstOrNull() ?: return@observe
                    when (autoWork.state) {
                        WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING -> status.text = autoWork.progress.getString("status") ?: "Автопоиск работает в фоне…"
                        WorkInfo.State.SUCCEEDED -> status.text = "Автопоиск завершён. Сохранено видео: " + autoWork.outputData.getInt("total_saved", 0)
                        WorkInfo.State.FAILED -> status.text = "Автопоиск завершился с ошибкой: " + (autoWork.outputData.getString("error") ?: "неизвестно")
                        WorkInfo.State.CANCELLED -> status.text = "Автопоиск остановлен."
                        else -> Unit
                    }
                }
            WorkManager.getInstance(applicationContext)
                .getWorkInfosForUniqueWorkLiveData("shorts_clip_pipeline")
                .observe(this) { infos ->
                    val work = infos.firstOrNull() ?: return@observe
                    when (work.state) {
                        WorkInfo.State.ENQUEUED -> status.text = "Задача ожидает запуска в фоне…"
                        WorkInfo.State.RUNNING -> {
                            val message = work.progress.getString("status") ?: "Обработка видео в фоне…"
                            val percent = work.progress.getInt("progress", 0)
                            status.text = "$message ($percent%)"
                        }
                        WorkInfo.State.SUCCEEDED -> status.text = "ГОТОВО! Видео сохранено в Movies/AI Video Studio."
                        WorkInfo.State.FAILED -> status.text = "Ошибка фоновой обработки: " +
                            (work.outputData.getString("error") ?: "неизвестная ошибка")
                        WorkInfo.State.CANCELLED -> status.text = "Фоновая обработка отменена."
                        else -> Unit
                    }
                }
        } catch (e: Exception) {
            status.text = "Студия открыта. Фоновый модуль пока недоступен: ${e.message ?: "ошибка инициализации"}"
        }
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
