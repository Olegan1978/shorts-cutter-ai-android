package com.shortscutter.app

/**
 * Personal-use edition: every feature included in this app is available
 * without subscriptions, trial periods, or PRO entitlements.
 */
internal class ProAccess {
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

    fun isAllowed(feature: Feature): Boolean = true
}
