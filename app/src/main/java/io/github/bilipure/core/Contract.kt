package io.github.bilipure.core

/** Names both processes agree on: the host-side hooks and the module app. */
object Contract {
    const val MODULE_PACKAGE = "io.github.bilipure"
    /** Logcat tag of both processes. */
    const val LOG_TAG = "BiliPure"

    const val SETTINGS_ACTIVITY = "io.github.bilipure.app.SettingsActivity"

    /** Remote preferences group. The host reads it read-only, the module app reads and writes it. */
    const val PREFS_GROUP = "bilipure"

    /** `ArrayList<String>` made by [DiagnosticsCodec.encode]. */
    const val EXTRA_DIAGNOSTICS = "io.github.bilipure.extra.DIAGNOSTICS"
}
