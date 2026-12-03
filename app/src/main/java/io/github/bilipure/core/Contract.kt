package io.github.bilipure.core

/** Names both processes agree on: the host-side hooks and the module app. */
object Contract {
    const val MODULE_PACKAGE = "io.github.bilipure"

    const val HOST_PACKAGE = "tv.danmaku.bili"

    /** Logcat tag of both processes. */
    const val LOG_TAG = "BiliPure"

    const val SETTINGS_ACTIVITY = "io.github.bilipure.app.SettingsActivity"

    /** Remote preferences group. The host reads it read-only, the module app reads and writes it. */
    const val PREFS_GROUP = "bilipure"

    const val REPORT_AUTHORITY = "io.github.bilipure.report"
    const val METHOD_PUBLISH = "publish"

    /** `ArrayList<String>` made by [DiagnosticsCodec.encode]. */
    const val EXTRA_LINES = "lines"

    const val KEY_REPORT_REQUEST = "report_request"

    const val KEY_SIMULATE_RENAME = "simulate_rename"

    const val KEY_LOCATIONS = "locations"
}
