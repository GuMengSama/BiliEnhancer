package io.github.bilienhancer.core

/** Names both processes agree on: the host-side hooks and the module app. */
object Contract {
    const val MODULE_PACKAGE = "io.github.bilienhancer"

    const val HOST_PACKAGE = "tv.danmaku.bili"

    /** Bilibili's process for mini-games, mini-apps and the reward ads they show. */
    const val WEB_PROCESS = "$HOST_PACKAGE:web"

    /** Logcat tag of both processes. */
    const val LOG_TAG = "BiliEnhancer"

    const val SETTINGS_ACTIVITY = "io.github.bilienhancer.app.SettingsActivity"

    /** Remote preferences group. The host reads it read-only, the module app reads and writes it. */
    const val PREFS_GROUP = "bilienhancer"

    const val REPORT_AUTHORITY = "io.github.bilienhancer.report"
    const val METHOD_PUBLISH = "publish"

    /** The module app's provider that writes the settings. The host cannot write its read-only remote preferences, so it asks this one. */
    const val CONFIG_AUTHORITY = "io.github.bilienhancer.config"
    const val METHOD_PUT = "put"

    /** The value of a put: a `Boolean`, an `Int` or a `String`, as [Write.parse] reads it. */
    const val EXTRA_VALUE = "value"

    /** The reply of a put: a `Boolean` saying whether it was saved, and a `String` that says why not. */
    const val EXTRA_SAVED = "saved"
    const val EXTRA_REASON = "reason"

    /** Boolean extra of the host's settings activity: show BiliEnhancer's page in it. */
    const val EXTRA_IN_APP = "io.github.bilienhancer.in_app"

    /** Optional [Category.name] extra of the host's settings activity: open one category's sub-page. */
    const val EXTRA_CATEGORY = "io.github.bilienhancer.category"

    /** Boolean extra of [SETTINGS_ACTIVITY]: open the status detail page directly instead of the main page. */
    const val EXTRA_OPEN_STATUS = "io.github.bilienhancer.open_status"

    /** Boolean extra of [SETTINGS_ACTIVITY]: open the Mine page's visual editor directly. */
    const val EXTRA_OPEN_MINE_EDITOR = "io.github.bilienhancer.open_mine_editor"

    /** Method on [REPORT_AUTHORITY] that publishes the host's live Mine snapshot. */
    const val METHOD_PUBLISH_MINE_SNAPSHOT = "publish_mine_snapshot"

    /** `String` extra of a [METHOD_PUBLISH_MINE_SNAPSHOT] call: a [MineSnapshot] made by [MineSnapshotCodec.encode]. */
    const val EXTRA_MINE_SNAPSHOT = "mine_snapshot"

    /**
     * Method on [REPORT_AUTHORITY] that returns the Mine snapshot the module app stored last, in the same
     * [EXTRA_MINE_SNAPSHOT] extra of its reply, or no reply when it has none. Only the host may call it.
     */
    const val METHOD_READ_MINE_SNAPSHOT = "read_mine_snapshot"

    /**
     * Method on [REPORT_AUTHORITY] that reads back one stored Mine-page icon: [EXTRA_MINE_ICON_KEY] in, the bytes in the
     * [EXTRA_MINE_ICON_BYTES] extra of its reply, or no reply when there is none. Only the host may call it.
     */
    const val METHOD_READ_MINE_ICON = "read_mine_icon"

    /** Method on [REPORT_AUTHORITY] that publishes one icon the host shows on the Mine page. */
    const val METHOD_PUBLISH_MINE_ICON = "publish_mine_icon"

    /** `String` extra of a [METHOD_PUBLISH_MINE_ICON] call: the [MineIcons] key. */
    const val EXTRA_MINE_ICON_KEY = "mine_icon_key"

    /** `ByteArray` extra of a [METHOD_PUBLISH_MINE_ICON] call: the encoded image, at most [MineIcons.MAX_BYTES]. */
    const val EXTRA_MINE_ICON_BYTES = "mine_icon_bytes"

    /** `ArrayList<String>` made by [DiagnosticsCodec.encode]. */
    const val EXTRA_LINES = "lines"

    const val KEY_REPORT_REQUEST = "report_request"

    const val KEY_SIMULATE_RENAME = "simulate_rename"

    const val KEY_LOCATIONS = "locations"
}
