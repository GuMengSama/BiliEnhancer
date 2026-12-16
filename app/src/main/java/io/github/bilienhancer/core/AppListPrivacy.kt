package io.github.bilienhancer.core

/** The legacy Neurons event the daily offline probe sent its matched packages under, AES-encrypted, as `applist`. */
private const val AD_APP_LIST_EVENT = "ad.startup.applist.sys"

/** The Neurons event the main startup probe sends every user-installed package under, encrypted, as `applist`. */
private const val STARTUP_APP_LIST_EVENT = "main.startup.applist.sys"

/** The tag of every BLog line `AppListHelper` writes, among them the matched packages before and after encryption. */
private const val APP_LIST_LOG_TAG = "ad-applist"

// Only the startup package probe uses this daily gate. The Runnable itself is renamed between releases.
internal val STARTUP_APP_LIST_PROBE = MethodRef(
    "com.bilibili.lib.biliid.internal.storage.prefs.EnvironmentPrefHelper", "isTodayFirstAppCoexist",
)

private val APP_LIST_KEYS = mapOf(
    AD_APP_LIST_EVENT to setOf("applist", "cnt", "count"),
    STARTUP_APP_LIST_EVENT to setOf("applist"),
)

internal fun withoutAppList(event: Any?, extras: Any?): Map<*, *>? {
    val keys = APP_LIST_KEYS[event] ?: return null
    if (extras !is Map<*, *> || extras.keys.none { it in keys }) return null
    return LinkedHashMap(extras).apply { this.keys.removeAll(keys) }
}

/** Stop scheduling without changing the day mark. Filter both queues for probes already scheduled or persisted. */
internal val appListPrivacyRules = listOf(
    Rule.Method(STARTUP_APP_LIST_PROBE) {
        Blocked.add(1)
        // Router counts a transform only when it changes the original result.
        Outcome.Transform { false }
    },
    // A launch task scheduled before the switch was enabled may still fire.
    Rule.Method(NEURONS_REPORT, optional = true) { call ->
        if (call.args[2] != STARTUP_APP_LIST_EVENT) return@Method Outcome.Proceed
        Blocked.add(1)
        Outcome.Return(null)
    },
    replayRule(NEURON_EVENT_CTOR, ::withoutAppList),
    replayRule(STORED_EVENT_CTOR, ::withoutAppList),
    Rule.Method(MethodRef("tv.danmaku.android.log.BLog", "d", listOf("java.lang.String", "java.lang.String")), optional = true) { call ->
        if (call.args[0] == APP_LIST_LOG_TAG) Outcome.Return(null) else Outcome.Proceed
    },
)
