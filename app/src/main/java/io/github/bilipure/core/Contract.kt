package io.github.bilipure.core

/** Names both processes agree on: the host-side hooks and the module app. */
object Contract {
    const val MODULE_PACKAGE = "io.github.bilipure"

    /** The only app BiliPure hooks. */
    const val HOST_PACKAGE = "tv.danmaku.bili"

    /** Logcat tag of both processes. */
    const val LOG_TAG = "BiliPure"

    const val SETTINGS_ACTIVITY = "io.github.bilipure.app.SettingsActivity"

    /** Remote preferences group. The host reads it read-only, the module app reads and writes it. */
    const val PREFS_GROUP = "bilipure"

    /** The module app's provider. The host calls [METHOD_PUBLISH] on it with the report as [EXTRA_LINES]. */
    const val REPORT_AUTHORITY = "io.github.bilipure.report"
    const val METHOD_PUBLISH = "publish"

    /** `ArrayList<String>` made by [DiagnosticsCodec.encode]. */
    const val EXTRA_LINES = "lines"

    /** Remote preference, a String. The module app writes a fresh nonce to ask the host for a report. The host answers by equality. */
    const val KEY_REPORT_REQUEST = "report_request"

    /** Remote preference, a set of hook point ids. A debug build scans these points as not found instead of hooking them. */
    const val KEY_DEBUG_FAULTS = "debug_faults"
}
