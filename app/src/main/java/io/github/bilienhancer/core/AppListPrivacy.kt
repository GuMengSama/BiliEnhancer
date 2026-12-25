package io.github.bilienhancer.core

/** The legacy Neurons event the daily offline probe sent its matched packages under, AES-encrypted, as `applist`. */
private const val AD_APP_LIST_EVENT = "ad.startup.applist.sys"

/** The Neurons event the main startup probe sends every user-installed package under, encrypted, as `applist`. */
private const val STARTUP_APP_LIST_EVENT = "main.startup.applist.sys"

/** The Neurons event each sign-in sends every user-installed package under, encrypted, as `applist`. */
private const val LOGIN_APP_LIST_EVENT = "main.login.applist.sys"

/** The Neurons event the device fingerprint sends, unencrypted, with every package it read at a cold start. */
internal const val FINGERPRINT_APP_LIST_EVENT = "privacy.applist"

/** The header that carries up to 100 encrypted packages on the first feed request after an install or an update. */
private const val APP_LIST_HEADER = "AppList"

/** The tag of every BLog line `AppListHelper` writes, among them the matched packages before and after encryption. */
private const val APP_LIST_LOG_TAG = "ad-applist"

// Only the startup package probe uses this daily gate. The Runnable itself is renamed between releases.
internal val STARTUP_APP_LIST_PROBE = MethodRef(
    "com.bilibili.lib.biliid.internal.storage.prefs.EnvironmentPrefHelper", "isTodayFirstAppCoexist",
)

/**
 * The host's shared list of installed packages. In 9.25 its only callers are reports: the startup and sign-in events,
 * the [APP_LIST_HEADER] of both feed APIs and [APP_LIST_UPLOAD].
 */
internal val INSTALLED_APPS = MethodRef("tv.danmaku.android.util.InstalledAppsUtils\$Companion", "getInstalledApps")

/** The blocking stub of `bilibili.gaia.gw.Gaia/ExClimbAppleTrees`, which uploads every package at startup, once a day. */
internal val APP_LIST_UPLOAD = MethodRef(
    "com.bapis.bilibili.gaia.gw.GaiaMoss", "executeExClimbAppleTrees", listOf("com.bapis.bilibili.gaia.gw.GaiaEncryptMsgReq"),
)

internal val ADD_HEADER = MethodRef("okhttp3.Request\$Builder", "addHeader", listOf("java.lang.String", "java.lang.String"))

internal val NEURONS_TRACK = MethodRef(
    "com.bilibili.lib.neuron.api.Neurons", "trackT",
    listOf("boolean", "java.lang.String", "java.util.Map", "int", "kotlin.jvm.functions.Function0"),
)

private val APP_LIST_KEYS = mapOf(
    AD_APP_LIST_EVENT to setOf("applist", "cnt", "count"),
    STARTUP_APP_LIST_EVENT to setOf("applist"),
    LOGIN_APP_LIST_EVENT to setOf("applist"),
    FINGERPRINT_APP_LIST_EVENT to
        setOf("from_appinfo_sys", "from_appinfo_app", "from_appinfo_queryIntent", "from_appinfo_query_missing"),
)

private val APP_LIST_REPORTS = setOf(STARTUP_APP_LIST_EVENT, LOGIN_APP_LIST_EVENT)

internal fun withoutAppList(event: Any?, extras: Any?): Map<*, *>? {
    val keys = APP_LIST_KEYS[event] ?: return null
    if (extras !is Map<*, *> || extras.keys.none { it in keys }) return null
    return LinkedHashMap(extras).apply { this.keys.removeAll(keys) }
}

/**
 * [INSTALLED_APPS] answers an empty list, so its reports have no package to send. They would still go out and say the
 * device has no apps, so each is also stopped: the startup probe is never scheduled and its day mark stays, both events
 * are dropped, the header is left off, and [APP_LIST_UPLOAD] answers null, which its caller takes for a reply
 * without a trace ID: it saves its day mark and does not retry. The device fingerprint reads the packages another way and
 * keeps the few it holds itself, which [deviceFingerprint] takes out; only its [FINGERPRINT_APP_LIST_EVENT] is dropped here.
 * Both queues are filtered for rows saved earlier.
 */
internal val appListPrivacyRules = listOf(
    Rule.Method(INSTALLED_APPS) { Outcome.Return(emptyList<Any>()) },
    Rule.Method(APP_LIST_UPLOAD, optional = true) {
        Blocked.add(1)
        Outcome.Return(null)
    },
    Rule.Method(ADD_HEADER, optional = true) { call ->
        if (call.args[0] == APP_LIST_HEADER) Outcome.Return(call.receiver) else Outcome.Proceed
    },
    Rule.Method(STARTUP_APP_LIST_PROBE) {
        Blocked.add(1)
        // Router counts a transform only when it changes the original result.
        Outcome.Transform { false }
    },
    // Every shorter `report` ends here. A launch task scheduled before the switch was enabled may still fire.
    Rule.Method(NEURONS_REPORT_FULL, optional = true) { call ->
        if (call.args[2] !in APP_LIST_REPORTS) return@Method Outcome.Proceed
        Blocked.add(1)
        Outcome.Return(null)
    },
    Rule.Method(NEURONS_TRACK, optional = true) { call ->
        if (call.args[1] != FINGERPRINT_APP_LIST_EVENT) return@Method Outcome.Proceed
        Blocked.add(1)
        Outcome.Return(null)
    },
    replayRule(NEURON_EVENT_CTOR, ::withoutAppList),
    replayRule(STORED_EVENT_CTOR, ::withoutAppList),
    replayRule(KMP_STORED_EVENT_CTOR, ::withoutAppList),
    Rule.Method(MethodRef("tv.danmaku.android.log.BLog", "d", listOf("java.lang.String", "java.lang.String")), optional = true) { call ->
        if (call.args[0] == APP_LIST_LOG_TAG) Outcome.Return(null) else Outcome.Proceed
    },
)
