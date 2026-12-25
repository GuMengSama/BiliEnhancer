package io.github.bilienhancer.core

import java.io.File

private const val CRASH_REPORTER = "com.bilibili.lib.crashreport.CrashReporter"
private const val BL_CRASH = "com.bilibili.lib.blcrash.BLCrash"
private val EXTRA_STRINGS = listOf("java.lang.String", "java.lang.String")

/** The key the WebView hook passes to both `addExtra`s, which store it as `extra_webview_url`. */
private const val WEBVIEW_EXTRA = "webview_url"

/**
 * The crash fields that say where the user went: the activity history, the last WebView address and the last route
 * opened. They are blanked, never removed, so the reports keep their shape.
 */
private val NAVIGATION_KEYS = setOf("page_history", "extra_webview_url", WEBVIEW_EXTRA, "deeplink")

/** The JSON of the business extras, whose `infra` object repeats the last route. */
private const val BIZ_EXT_KEY = "bus_extended_fields"

/** The first lines of a tombstone, sent when BLCrash finds no stack. */
private const val ORIGIN_LOG_KEY = "origin_log"

/** The Neurons events Bugly's crash callback (`infra.crash`) and BLCrash's reports (`infra.xcrash`) go out as. */
private val CRASH_EVENTS = setOf("infra.crash", "infra.xcrash")

/** The entry points of [CRASH_EVENTS]. A fresh event reaches the KMP queue without passing [NEURON_EVENT_CTOR]. */
internal val CRASH_TRACKS = listOf("trackCrash", "trackXCrash", "trackXCrashInCurrentProcess")
    .map { MethodRef("com.bilibili.lib.neuron.api.Neurons", it, listOf("java.util.Map", "kotlin.jvm.functions.Function0")) }

/** The tombstone sections, each a `Name:` line and its text up to a blank line, that hold the history and the address. */
private val NAVIGATION_SECTIONS = setOf("PageHistory:", "extra_webview_url:")

private val NAVIGATION_FIELD = Regex(""""(${NAVIGATION_KEYS.joinToString("|")})"\s*:\s*"(?:[^"\\]|\\.)*+"""")

/** Bugly's crash record keeps the user data from `putUserData` in `S` and the crash callback's extras in `O`. */
private val BUGLY_RECORD_MAPS = listOf("S", "O")

/** [json] with every [NAVIGATION_KEYS] string field blank, at any depth. Text that is not JSON passes as it is. */
internal fun withoutNavigationFields(json: String): String = NAVIGATION_FIELD.replace(json) { "\"${it.groupValues[1]}\":\"\"" }

/** A tombstone's [text] with the [NAVIGATION_SECTIONS] left empty and [withoutNavigationFields] run on every other line. */
internal fun withoutNavigationSections(text: String): String {
    var skipping = false
    return text.split('\n').mapNotNull { line ->
        when {
            skipping && line.isEmpty() -> line.also { skipping = false }
            skipping -> null
            line in NAVIGATION_SECTIONS -> line.also { skipping = true }
            else -> withoutNavigationFields(line)
        }
    }.joinToString("\n")
}

/** A copy of the crash [record] with its navigation blank. Null when it is not a map or has nothing to blank. */
internal fun withoutNavigation(record: Any?): Map<*, *>? {
    if (record !is Map<*, *>) return null
    var copy: MutableMap<Any?, Any?>? = null
    for ((key, value) in record) {
        if (value !is String) continue
        val clean = when (key) {
            in NAVIGATION_KEYS -> ""
            BIZ_EXT_KEY -> withoutNavigationFields(value)
            ORIGIN_LOG_KEY -> withoutNavigationSections(value)
            else -> value
        }
        if (clean != value) (copy ?: LinkedHashMap<Any?, Any?>(record).also { copy = it })[key] = clean
    }
    return copy
}

/** The extras of a [CRASH_EVENTS] report [withoutNavigation]. Null for other events. */
internal fun withoutCrashNavigation(event: Any?, extras: Any?): Map<*, *>? = if (event in CRASH_EVENTS) withoutNavigation(extras) else null

/** Gives a Bugly [record] its [maps] [withoutNavigation]. A record without them stays as it is. */
internal fun forgetBuglyNavigation(record: Any?, maps: List<String>) {
    record ?: return
    for (name in maps) {
        val field = runCatching { record.javaClass.getField(name) }.getOrNull()?.takeIf { it.type == Map::class.java } ?: continue
        withoutNavigation(field.get(record))?.let { field.set(record, it) }
    }
}

// The host owns the file and its retention policy. Do not modify the original file or leave a second copy.
// Keep structured reports, but skip raw attachments with navigation markers or unreadable contents.
private val ATTACHMENT_MARKERS = NAVIGATION_KEYS + NAVIGATION_SECTIONS
private val OVERLAP = ATTACHMENT_MARKERS.maxOf { it.length } - 1

private fun safeAttachment(path: String): Boolean = try {
    File(path).bufferedReader(Charsets.ISO_8859_1).use { reader ->
        val buffer = CharArray(8192)
        var tail = ""
        while (true) {
            val n = reader.read(buffer)
            if (n < 0) break
            val text = tail + String(buffer, 0, n)
            if (ATTACHMENT_MARKERS.any { it in text }) return false
            tail = text.takeLast(OVERLAP)
        }
        true
    }
} catch (_: java.io.IOException) {
    false
} catch (_: SecurityException) {
    false
}

/** Answers a `webview_url` extra with nothing, so the address is not kept. */
private fun webviewExtraRule(className: String, count: Boolean) = Rule.Method(MethodRef(className, "addExtra", EXTRA_STRINGS)) { call ->
    if (call.args[0] != WEBVIEW_EXTRA) return@Method Outcome.Proceed
    if (count) Blocked.add(1)
    Outcome.Return(null)
}

/**
 * Both crash reporters say where the user went before a crash. The WebView hook gives every loaded address to
 * `CrashReporter.addExtra` and `BLCrash.addExtra` as `webview_url`; the first passes it to Bugly's user data. Both
 * reporters read the history of the last 600 activity events, with times, from `IPCAppStateManager`, and both add the
 * last route opened as `deeplink`. Bugly's records upload from its database, BLCrash's from its tombstones and
 * `bl_crash_sp` on the next launch, and the Neurons rows when the queue drains, so a crash from before the switch was
 * on can still carry them.
 *
 * The address is never stored and the history reads as empty. Every place a report becomes an upload blanks
 * `page_history`, `extra_webview_url` and `deeplink`, also inside `bus_extended_fields`: Bugly's crash and session
 * packet builders (a session copies the user data, the last address with it), the Neurons events in [CRASH_EVENTS] and the CrashReport log. Sensitive raw attachments are withheld. Stacks, threads, logcat, versions, device fields and
 * the activity names `last_activity` and `top_activity` still go.
 *
 * A block counts an address kept out. The builders do not count: a record is built again on each retry.
 */
internal val crashNavigationPrivacy = Feature(
    key = Features.CRASH_NAVIGATION_PRIVACY,
    tally = Tally.BLOCKS,
    title = "隐藏崩溃报告中的浏览记录",
    category = Category.PRIVACY,
    topic = Topic.PRIVACY_LOG,
    subprocesses = Contract.SUPPORTED_SUBPROCESSES,
    rules = listOf(
        webviewExtraRule(CRASH_REPORTER, count = true),
        webviewExtraRule(BL_CRASH, count = false),
        Rule.Method(MethodRef("com.bilibili.base.ipc.IPCAppStateManager", "getActivityHistory", listOf("android.content.Context"))) {
            Outcome.Return("")
        },
        Rule.Method(
            MethodRef(
                "com.tencent.bugly.crashreport.crash.b",
                "a",
                listOf("android.content.Context", "com.tencent.bugly.crashreport.crash.CrashDetailBean", "com.tencent.bugly.crashreport.common.info.a"),
            ),
        ) { call ->
            forgetBuglyNavigation(call.args[1], BUGLY_RECORD_MAPS)
            Outcome.Watched
        },
        Rule.Method(BUGLY_SESSION_UPLOAD) { call ->
            forgetBuglyNavigation(call.args[0], listOf(BUGLY_SESSION_DATA))
            Outcome.Watched
        },
        Rule.Method(MethodRef("com.bilibili.lib.blcrash.b", "i", listOf("java.util.Map"))) { call ->
            val path = (call.args[0] as? Map<*, *>)?.get("log_path") as? String
            if (path != null && !safeAttachment(path)) Outcome.Return(null) else Outcome.Proceed
        },
        Rule.Method(MethodRef("com.bilibili.lifeevent.LifeEventLog", "report", listOf("java.lang.String", "java.util.Map")), optional = true) { call ->
            if (call.args[0] != "CrashReport") return@Method Outcome.Proceed
            val clean = withoutNavigation(call.args[1]) ?: return@Method Outcome.Proceed
            Outcome.Rewrite(listOf("CrashReport", clean))
        },
        replayRule(NEURON_EVENT_CTOR, ::withoutCrashNavigation),
        replayRule(STORED_EVENT_CTOR, ::withoutCrashNavigation),
        replayRule(KMP_STORED_EVENT_CTOR, ::withoutCrashNavigation),
    ) + CRASH_TRACKS.map { track ->
        Rule.Method(track, optional = true) { call ->
            withoutNavigation(call.args[0])?.let { Outcome.Rewrite(listOf(it, call.args[1])) } ?: Outcome.Proceed
        }
    },
)
