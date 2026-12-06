package com.shortscutter.app

/**
 * Central feature-entitlement model for the Free / PRO editions.
 *
 * IMPORTANT: PRO is intentionally not unlockable from local preferences.
 * A future payment integration must obtain a verified entitlement from the
 * licensing backend before setting [proActive] to true.
 */
internal class ProAccess(
    private val proActive: Boolean = false
) {
    enum class Feature {
        MANUAL_TRIM,
        PREVIEW,
        EXPORT_720P,
        EXPORT_1080P,
        FORMAT_9_16,
        FORMAT_16_9,
        FORMAT_1_1,
        SMART_MOMENTS
    }

    fun isAllowed(feature: Feature): Boolean {
        return when (feature) {
            Feature.MANUAL_TRIM,
            Feature.PREVIEW,
            Feature.EXPORT_720P,
            Feature.FORMAT_9_16 -> true

            Feature.EXPORT_1080P,
            Feature.FORMAT_16_9,
            Feature.FORMAT_1_1,
            Feature.SMART_MOMENTS -> proActive
        }
    }

    companion object {
        const val MONTHLY_PRICE_RUB = 299
        const val LIFETIME_PRICE_RUB = 1490
    }
}
