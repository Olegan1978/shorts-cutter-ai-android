package com.shortscutter.app

import android.content.Context

/**
 * Personal-use edition: unlimited local exports.
 * No trial countdown, daily quota, subscription, or PRO lock.
 */
internal class TrialAccess(context: Context) {
    fun trialDaysRemaining(): Int = Int.MAX_VALUE

    fun statusLabel(): String = "Личный режим · без подписки · клипы без ограничений"

    fun remainingExports(): Int = Int.MAX_VALUE

    fun recordExport() {
        // Unlimited exports in the personal-use edition.
    }

    companion object {
        const val DAILY_EXPORT_LIMIT = Int.MAX_VALUE
    }
}
