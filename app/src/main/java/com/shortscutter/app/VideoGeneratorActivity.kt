package com.shortscutter.app

import android.app.Activity
import android.content.ContentValues
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.ViewGroup
import android.widget.*
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class VideoGeneratorActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val bg = Color.rgb(13, 18, 31)
    private val panel = Color.rgb(25, 34, 52)
    private val accent = Color.rgb(91, 156, 255)
    private lateinit var tokenInput: EditText
    private lateinit var promptInput: EditText
    private lateinit var durationSpinner: Spinner
    private lateinit var resolutionSpinner: Spinner
    private lateinit var ratioSpinner: Spinner
    private lateinit var status: TextView
    private lateinit var generateButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(26))
            setBackgroundColor(bg)
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(root) }
        root.addView(label("🎥  REPLICATE VIDEO GENERATOR", 23f, Color.WHITE, true))
        root.addView(label("Генерация видео по тексту через облачную модель Seedance 1 Pro.", 14f, Color.LTGRAY))
        root.addView(section("1. API-КЛЮЧ REPLICATE"))
        tokenInput = EditText(this).apply {
            hint = "r8_..."
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            setPadding(dp(12), dp(10), dp(12), dp(10)); setBackgroundColor(panel)
            setText(ReplicateTokenStore.load(this@VideoGeneratorActivity))
        }
        root.addView(tokenInput, params())
        val saveToken = button("СОХРАНИТЬ КЛЮЧ НА ТЕЛЕФОНЕ")
        saveToken.setOnClickListener {
            val value = tokenInput.text.toString().trim()
            if (!value.startsWith("r8_") || value.length < 20) tokenInput.error = "Проверь API-ключ Replicate"
            else {
                ReplicateTokenStore.save(this, value)
                status.text = "Ключ сохранён в зашифрованном виде на этом устройстве."
            }
        }
        root.addView(saveToken, params())
        root.addView(section("2. ОПИСАНИЕ ВИДЕО"))
        promptInput = EditText(this).apply {
            hint = "Опиши сцену, движение камеры, персонажей и действие..."
            setText(intent.getStringExtra("video_prompt") ?: "")
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            textSize = 15f; minLines = 5; maxLines = 9; gravity = android.view.Gravity.TOP
            setPadding(dp(12), dp(10), dp(12), dp(10)); setBackgroundColor(panel)
        }
        root.addView(promptInput, params())
        root.addView(section("3. ДЛИТЕЛЬНОСТЬ"))
        durationSpinner = spinner(listOf("5 секунд", "8 секунд", "10 секунд", "12 секунд"))
        val requestedDuration = intent.getIntExtra("video_duration", 5)
        durationSpinner.setSelection(listOf(5, 8, 10, 12).indexOf(requestedDuration).coerceAtLeast(0))
        root.addView(durationSpinner, params())
        root.addView(section("4. КАЧЕСТВО"))
        resolutionSpinner = spinner(listOf("720p", "1080p"))
        root.addView(resolutionSpinner, params())
        root.addView(section("5. ФОРМАТ"))
        ratioSpinner = spinner(listOf("9:16 — Shorts / TikTok", "16:9 — горизонтальный", "1:1 — квадрат"))
        root.addView(ratioSpinner, params())
        generateButton = button("СОЗДАТЬ ВИДЕО")
        generateButton.setOnClickListener { startGeneration() }
        root.addView(generateButton, params())
        status = label("Готов к генерации. Для работы нужен API-ключ Replicate.", 14f, Color.rgb(174, 205, 255))
        root.addView(status, params())
        root.addView(space(12))
        root.addView(label("Важно: генерация выполняется в облаке и оплачивается по тарифам модели. Ключ хранится зашифрованным на устройстве. Для личного использования; для публичного приложения нужен защищённый сервер.", 12f, Color.GRAY))
        setContentView(scroll)
    }

    private fun startGeneration() {
        val token = tokenInput.text.toString().trim().ifBlank { ReplicateTokenStore.load(this) }
        val prompt = promptInput.text.toString().trim()
        if (!token.startsWith("r8_") || token.length < 20) { tokenInput.error = "Введи действующий API-ключ Replicate"; return }
        if (prompt.length < 10) { promptInput.error = "Опиши видео подробнее"; return }
        ReplicateTokenStore.save(this, token)
        val seconds = durationSpinner.selectedItem.toString().substringBefore(" ").toInt()
        val resolution = resolutionSpinner.selectedItem.toString()
        val ratio = when (ratioSpinner.selectedItemPosition) { 1 -> "16:9"; 2 -> "1:1"; else -> "9:16" }
        generateButton.isEnabled = false
        status.text = "Отправляю запрос в Replicate…"
        executor.execute {
            try {
                val request = JSONObject().put("input", JSONObject()
                    .put("prompt", prompt).put("duration", seconds).put("resolution", resolution)
                    .put("aspect_ratio", ratio).put("fps", 24).put("camera_fixed", false))
                val created = apiRequest("POST", "https://api.replicate.com/v1/models/bytedance/seedance-1-pro/predictions", token, request.toString())
                val id = created.optString("id")
                if (id.isBlank()) throw IllegalStateException("Replicate не вернул ID задачи: $created")
                val getUrl = created.optJSONObject("urls")?.optString("get")
                    ?.takeIf { it.startsWith("https://api.replicate.com/") }
                    ?: "https://api.replicate.com/v1/predictions/$id"
                updateStatus("Задача создана. Генерация видео идёт…")
                var result = created
                var state = created.optString("status")
                var attempts = 0
                while (state !in listOf("succeeded", "successful", "failed", "canceled") && attempts < 360) {
                    Thread.sleep(5000)
                    result = apiRequest("GET", getUrl, token, null)
                    state = result.optString("status")
                    attempts++
                    updateStatus("Генерация: $state • проверка $attempts")
                }
                if (state !in listOf("succeeded", "successful")) throw IllegalStateException(result.optString("error").ifBlank { "Задача завершилась со статусом: $state" })
                val videoUrl = findOutputUrl(result.opt("output")) ?: throw IllegalStateException("Ссылка на готовое видео не найдена.")
                updateStatus("Видео готово. Скачиваю на телефон…")
                val saved = downloadVideo(videoUrl)
                runOnUiThread { status.text = "ГОТОВО! Видео сохранено: $saved"; generateButton.isEnabled = true }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Ошибка: " + (e.message ?: "не удалось выполнить запрос"); generateButton.isEnabled = true }
            }
        }
    }

    private fun apiRequest(method: String, address: String, token: String, body: String?): JSONObject {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            requestMethod = method; connectTimeout = 30000; readTimeout = 90000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json"); setRequestProperty("Accept", "application/json")
            if (body != null) { doOutput = true; outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) } }
        }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        connection.disconnect()
        if (code !in 200..299) {
            val message = try { JSONObject(response).optString("detail").ifBlank { JSONObject(response).optString("title") } } catch (_: Exception) { response }
            throw IllegalStateException("HTTP $code: $message")
        }
        return JSONObject(response)
    }

    private fun findOutputUrl(value: Any?): String? {
        return when (value) {
        is String -> value.takeIf { it.startsWith("https://") }
        is org.json.JSONArray -> {
            for (i in 0 until value.length()) { val found = findOutputUrl(value.opt(i)); if (found != null) return found }
            null
        }
        is JSONObject -> {
            val keys = value.keys()
            while (keys.hasNext()) { val found = findOutputUrl(value.opt(keys.next())); if (found != null) return found }
            null
        }
        else -> null
        }
    }

    private fun downloadVideo(videoUrl: String): String {
        val connection = URL(videoUrl).openConnection().apply { connectTimeout = 30000; readTimeout = 120000 }
        val fileName = "AI_Shorts_" + System.currentTimeMillis() + ".mp4"
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/AI Shorts Factory")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri: Uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: throw IllegalStateException("Не удалось создать файл в галерее")
            try {
                contentResolver.openOutputStream(uri)?.use { output -> connection.getInputStream().use { input -> input.copyTo(output) } }
                    ?: throw IllegalStateException("Не удалось открыть файл для записи")
                contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                return "Галерея → Видео → AI Shorts Factory"
            } catch (e: Exception) { contentResolver.delete(uri, null, null); throw e }
        } else {
            val folder = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
            val file = File(folder, fileName)
            connection.getInputStream().use { input -> file.outputStream().use { output -> input.copyTo(output) } }
            return file.absolutePath
        }
    }

    private fun updateStatus(message: String) = runOnUiThread { status.text = message }
    private fun section(value: String) = label(value, 13f, Color.rgb(133, 184, 255), true)
    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply { text = value; textSize = size; setTextColor(color); if (bold) setTypeface(null, android.graphics.Typeface.BOLD); setPadding(0, dp(5), 0, dp(5)) }
    private fun spinner(items: List<String>) = Spinner(this).apply {
        adapter = ArrayAdapter(this@VideoGeneratorActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setPadding(dp(8), dp(5), dp(8), dp(5)); setBackgroundColor(Color.rgb(232, 238, 248))
    }
    private fun button(value: String) = Button(this).apply {
        text = value; isAllCaps = false; textSize = 14f; setTextColor(Color.WHITE)
        setBackgroundTintList(android.content.res.ColorStateList.valueOf(accent))
    }
    private fun params() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(7); bottomMargin = dp(7) }
    private fun space(height: Int) = android.view.View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(height)) }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() { executor.shutdownNow(); super.onDestroy() }
}
