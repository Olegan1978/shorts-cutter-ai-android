package com.shortscutter.app

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

/**
 * Local free-tier counters. This is a convenience limit only; reinstalling or
 * clearing app data can reset it. Production trial enforcement requires a
 * licensing backend tied to a stable account/device entitlement.
 */
internal class TrialAccess(context: Context) {
    private val prefs = context.getSharedPreferences("free_trial_access", Context.MODE_PRIVATE)

    init {
        if (!prefs.contains(KEY_FIRST_LAUNCH)) {
            prefs.edit().putLong(KEY_FIRST_LAUNCH, System.currentTimeMillis()).apply()
        }
        refreshDayIfNeeded()
    }

    fun trialDaysRemaining(): Int {
        val first = prefs.getLong(KEY_FIRST_LAUNCH, System.currentTimeMillis())
        val remainingMs = first + TRIAL_DURATION_MS - System.currentTimeMillis()
        return ceil(remainingMs.coerceAtLeast(0L) / MILLIS_PER_DAY.toDouble()).toInt()
    }

    fun statusLabel(): String {
        val days = trialDaysRemaining()
        val left = remainingExports()
        return if (days > 0) {
            "Пробный период: осталось $days дн. · Бесплатно: $left/3 клипа сегодня"
        } else {
            "Пробный период завершён · Бесплатно: $left/3 клипа сегодня"
        }
    }

    fun remainingExports(): Int {
        refreshDayIfNeeded()
        return (DAILY_EXPORT_LIMIT - prefs.getInt(KEY_EXPORT_COUNT, 0)).coerceAtLeast(0)
    }

    fun recordExport() {
        refreshDayIfNeeded()
        prefs.edit().putInt(KEY_EXPORT_COUNT, prefs.getInt(KEY_EXPORT_COUNT, 0) + 1).apply()
    }

    private fun refreshDayIfNeeded() {
        val today = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        if (prefs.getString(KEY_DAY, null) != today) {
            prefs.edit().putString(KEY_DAY, today).putInt(KEY_EXPORT_COUNT, 0).apply()
        }
    }

    companion object {
        const val DAILY_EXPORT_LIMIT = 3
        private const val MILLIS_PER_DAY = 86_400_000L
        private const val TRIAL_DURATION_MS = 3L * MILLIS_PER_DAY
        private const val KEY_FIRST_LAUNCH = "first_launch_ms"
        private const val KEY_DAY = "export_day"
        private const val KEY_EXPORT_COUNT = "export_count"
    }
}
