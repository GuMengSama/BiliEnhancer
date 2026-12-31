package io.github.bilienhancer.core

/** Names both processes agree on: the host-side hooks and the module app. */
object Contract {
    const val MODULE_PACKAGE = "io.github.gumengsama.bilienhancer"

    const val HOST_PACKAGE = "tv.danmaku.bili"

    /** Bilibili's process for mini-games, mini-apps and the reward ads they show. */
    const val WEB_PROCESS = "$HOST_PACKAGE:web"

    /** Bilibili's process for offline videos, games and the APKs ads offer, which also starts the ad module. */
    const val DOWNLOAD_PROCESS = "$HOST_PACKAGE:download"

    /** Web and download both initialize the ad stack. */
    val SUBPROCESSES = setOf(WEB_PROCESS, DOWNLOAD_PROCESS)

    const val PUSH_PROCESS = "$HOST_PACKAGE:pushservice"

    /** Bilibili's process for its home screen widgets, which starts the device and crash SDKs too. */
    const val WIDGET_PROCESS = "$HOST_PACKAGE:widgetProvider"
    val SUPPORTED_SUBPROCESSES = SUBPROCESSES + PUSH_PROCESS + WIDGET_PROCESS

    /** Logcat tag shared across processes. */
    const val LOG_TAG = "BiliEnhancer"

    const val SETTINGS_ACTIVITY = "io.github.bilienhancer.app.SettingsActivity"

    /** The launcher's way to [SETTINGS_ACTIVITY]. Disabled while the icon is hidden, so nothing else may open it. */
    const val LAUNCHER_ALIAS = "io.github.bilienhancer.app.LauncherEntry"

    /** Remote preferences group. The host reads it read-only, the module app reads and writes it. */
    const val PREFS_GROUP = "bilienhancer"

    const val REPORT_AUTHORITY = "$MODULE_PACKAGE.report"
    const val METHOD_PUBLISH = "publish"

    /** Like [METHOD_PUBLISH], for the report of a run that is over. */
    const val METHOD_PUBLISH_PAST = "publish_past"

    /** In the reply of a publish: the [Origin.report] it is about, and the [Receipt.wire] that says what became of it. */
    const val EXTRA_REPORT_ID = "report_id"
    const val EXTRA_OUTCOME = "outcome"

    /** The module app's provider that writes the settings. The host cannot write its read-only remote preferences, so it asks this one. */
    const val CONFIG_AUTHORITY = "$MODULE_PACKAGE.config"
    const val METHOD_PUT = "put"

    /** The value of a put: a `Boolean`, an `Int` or a `String`, as [Write.parse] reads it. */
    const val EXTRA_VALUE = "value"

    /** The reply of a put: a `Boolean` saying whether it was saved, and a `String` that says why not. */
    const val EXTRA_SAVED = "saved"
    const val EXTRA_REASON = "reason"

    /**
     * Optional boolean on a put. When true, a text value is stored only if the current one is missing or blank,
     * so a generated id cannot overwrite one the module app already imported.
     */
    const val EXTRA_IF_EMPTY = "ifEmpty"

    /** Optional string on a put reply: the value left in place when [EXTRA_IF_EMPTY] refuses an overwrite. */
    const val EXTRA_KEPT = "kept"

    /** Boolean extra of the host's settings activity: show BiliEnhancer's page in it. */
    const val EXTRA_IN_APP = "$MODULE_PACKAGE.in_app"

    /** Optional [Category.name] extra of the host's settings activity: open one category's sub-page. */
    const val EXTRA_CATEGORY = "$MODULE_PACKAGE.category"

    /** String extra of [SETTINGS_ACTIVITY]: the [AppEntry] to open on. Without it the activity opens on [AppEntry.HOME]. */
    const val EXTRA_ENTRY = "$MODULE_PACKAGE.entry"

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

    /** A new value asks Bilibili to look for its missing hook points again and to report. */
    const val KEY_REPORT_REQUEST = "report_request"

    /** A new value asks Bilibili to report what it has, without touching anything. */
    const val KEY_SNAPSHOT_REQUEST = "snapshot_request"

    /** On the intent that opens Bilibili: when it was sent, in milliseconds since boot. Processes that started before then are to end. */
    const val EXTRA_RESTART_REQUEST = "$MODULE_PACKAGE.restart"

    /** Changes with every save of the settings, in the same commit. Not one of the settings. */
    const val KEY_CONFIG_REVISION = "config_revision"

    const val KEY_SIMULATE_RENAME = "simulate_rename"

    const val KEY_LOCATIONS = "locations"
}
