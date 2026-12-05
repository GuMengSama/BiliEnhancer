package io.github.bilienhancer.core

/** Names both processes agree on: the host-side hooks and the module app. */
object Contract {
    const val MODULE_PACKAGE = "io.github.bilienhancer"

    const val HOST_PACKAGE = "tv.danmaku.bili"

    /** Logcat tag of both processes. */
    const val LOG_TAG = "BiliEnhancer"

    const val SETTINGS_ACTIVITY = "io.github.bilienhancer.app.SettingsActivity"

    /** Remote preferences group. The host reads it read-only, the module app reads and writes it. */
    const val PREFS_GROUP = "bilienhancer"

    const val REPORT_AUTHORITY = "io.github.bilienhancer.report"
    const val METHOD_PUBLISH = "publish"

    /** `ArrayList<String>` made by [DiagnosticsCodec.encode]. */
    const val EXTRA_LINES = "lines"

    const val KEY_REPORT_REQUEST = "report_request"

    const val KEY_SIMULATE_RENAME = "simulate_rename"

    const val KEY_LOCATIONS = "locations"
}
