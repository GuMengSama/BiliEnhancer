package io.github.bilienhancer.core

/** The legacy Neurons event the daily offline probe sent its matched packages under, AES-encrypted, as `applist`. */
private const val APP_LIST_EVENT = "ad.startup.applist.sys"

/** The tag of every BLog line `AppListHelper` writes, among them the matched packages before and after encryption. */
private const val APP_LIST_LOG_TAG = "ad-applist"

private val APP_LIST_KEYS = setOf("applist", "cnt", "count")

internal fun withoutAppList(event: Any?, extras: Any?): Map<*, *>? {
    if (event != APP_LIST_EVENT || extras !is Map<*, *> || extras.keys.none { it in APP_LIST_KEYS }) return null
    return LinkedHashMap(extras).apply { keys.removeAll(APP_LIST_KEYS) }
}

/** The encrypted payload can be logged without a prefix. Suppress this probe's entire debug tag. */
internal val appListPrivacyRules = listOf(
    replayRule(NEURON_EVENT_CTOR, ::withoutAppList),
    replayRule(STORED_EVENT_CTOR, ::withoutAppList),
    Rule.Method(MethodRef("tv.danmaku.android.log.BLog", "d", listOf("java.lang.String", "java.lang.String")), optional = true) { call ->
        if (call.args[0] == APP_LIST_LOG_TAG) Outcome.Return(null) else Outcome.Proceed
    },
)
