package io.github.bilienhancer.core

/** The Neurons event the main process's launch task reports the app's permission and ad-personalization states under. */
private const val PERMISSION_STATUS_EVENT = "app.active.access-status.sys"

/** The states it carries: phone, location, calendar, camera, microphone, storage, and personalized ads, "open" or "close". */
private val PERMISSION_STATUS_KEYS = setOf(
    "phone_access", "location_access", "calendar_access", "camera_access", "microphone_access", "storage_access",
    "ad_recommend_access",
)

/**
 * The overload every map report ends in. The launch task calls `report(…, "001538", 1)`, which reaches it without passing
 * the four-argument [NEURONS_REPORT].
 */
internal val NEURONS_REPORT_FULL = MethodRef(
    "com.bilibili.lib.neuron.api.Neurons", "report",
    listOf("boolean", "int", "java.lang.String", "java.util.Map", "java.lang.String", "int", "boolean"),
)

/** A copy of a queued [PERMISSION_STATUS_EVENT] map without the states. Null for other events or a map without them. */
internal fun withoutPermissionStatus(event: Any?, extras: Any?): Map<*, *>? {
    if (event != PERMISSION_STATUS_EVENT || extras !is Map<*, *> || extras.keys.none { it in PERMISSION_STATUS_KEYS }) return null
    return LinkedHashMap(extras).apply { keys.removeAll(PERMISSION_STATUS_KEYS) }
}

/**
 * Each cold start the main process's launch task checks seven permission states and reports them to Neurons as
 * [PERMISSION_STATUS_EVENT]. The report is dropped; the checks themselves are read-only and stay, so permission
 * prompts and every feature that needs a permission work as before. Rows queued before the switch was on lose the
 * states when either queue replays them: the legacy one in the main process, the second in the push process.
 * A block counts a dropped report; replays do not count, since a row can be replayed more than once.
 */
internal val permissionPrivacy = Feature(
    key = Features.PERMISSION_PRIVACY,
    tally = Tally.BLOCKS,
    title = "阻止权限状态统计",
    summary = "启动时不再上报电话、位置、日历、相机、麦克风、存储权限和个性化广告开关的状态。权限申请和使用照常。",
    category = Category.PRIVACY,
    rules = listOf(
        Rule.Method(NEURONS_REPORT_FULL) { call ->
            if (call.args[2] != PERMISSION_STATUS_EVENT) return@Method Outcome.Proceed
            Blocked.add(1)
            Outcome.Return(null)
        },
        replayRule(NEURON_EVENT_CTOR, ::withoutPermissionStatus),
        replayRule(STORED_EVENT_CTOR, ::withoutPermissionStatus),
    ),
)
