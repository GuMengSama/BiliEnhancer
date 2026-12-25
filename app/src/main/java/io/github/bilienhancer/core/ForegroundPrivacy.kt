package io.github.bilienhancer.core

import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

private const val INFO_EYES_MANAGER = "com.bilibili.lib.infoeyes.InfoEyesManager"
private const val INFO_EYES_EVENT = "com.bilibili.lib.infoeyes.v2.InfoEyesEventV2"
private const val FOREGROUND_LOG_TAG = "reportForeground"

/** Every InfoEyes task is reported here: (force, task, fields). */
internal val INFO_EYES_REPORT = MethodRef(INFO_EYES_MANAGER, "report2", listOf("boolean", "java.lang.String", Array<String>::class.java.name))

/** The Neurons events the foreground activity report goes out as, chosen by `dausdk.exchange.enable`. */
private val FOREGROUND_EVENTS = setOf("app.active.startup-infra.sys", "app.active.startup-copy.sys")

/** The device identifiers in a foreground event: Android ID, IMEI, Wi-Fi MAC, OAID, DRM ID and the local buvid. */
private val FOREGROUND_KEYS = setOf("openudid", "idfa", "mac", "oaid", "drmid", "local_buvid", "is_open_vpn")

/** The InfoEyes task of the foreground report and its fields: (event, "show", androidId, imei, sessionId, oaid). */
private const val FOREGROUND_TASK = "000225"
private const val FOREGROUND_INFO_EYES_EVENT = "app.active.startup-copy.sys"
private val FOREGROUND_TASK_ID_INDEXES = listOf(2, 3, 5)

/** Where the fields follow the public query string in a [FOREGROUND_TASK] event's `|`-joined query string. */
private const val FOREGROUND_QUERY_MARKER = "|$FOREGROUND_INFO_EYES_EVENT|show|"

/** Keep session and timing information. Never change the host map or report a fabricated VPN state. */
internal fun withoutForegroundIds(event: Any?, extras: Any?): Map<*, *>? {
    if (event !in FOREGROUND_EVENTS || extras !is Map<*, *> || extras.keys.none { it in FOREGROUND_KEYS }) return null
    return LinkedHashMap(extras).apply { keys.removeAll(FOREGROUND_KEYS) }
}

/** [FOREGROUND_TASK]'s fields with the Android ID, IMEI and OAID blank. Null when it is another task or already blank. */
internal fun withoutForegroundTaskIds(task: Any?, fields: Any?): Array<String?>? {
    if (task != FOREGROUND_TASK || fields !is Array<*> || fields.size < 6 || fields[0] != FOREGROUND_INFO_EYES_EVENT) return null
    if (FOREGROUND_TASK_ID_INDEXES.all { fields[it].isNullOrBlankString() }) return null
    return Array(fields.size) { i -> if (i in FOREGROUND_TASK_ID_INDEXES) "" else fields[i] as String? }
}

/**
 * A stored [FOREGROUND_TASK] query string, `public|event|show|androidId|imei|sessionId|oaid`, with the Android ID, IMEI
 * and OAID blank. Null when it is not one or has nothing to blank.
 */
internal fun withoutForegroundQueryIds(query: String): String? {
    val start = query.indexOf(FOREGROUND_QUERY_MARKER)
    if (start < 0) return null
    val head = query.substring(0, start + FOREGROUND_QUERY_MARKER.length)
    val parts = query.substring(head.length).split('|', limit = 5).toMutableList()
    if (parts.size < 4) return null
    val ids = listOf(0, 1, 3)
    if (ids.all { parts[it].isEmpty() }) return null
    ids.forEach { parts[it] = "" }
    return head + parts.joinToString("|")
}

private fun Any?.isNullOrBlankString() = this == null || this == ""

/**
 * InfoEyes keeps an event's task and query string in two String fields of `InfoEyesEvent`, renamed between versions;
 * they are found by value. Each class's fields are looked up once.
 */
private val stringFields = ConcurrentHashMap<Class<*>, List<Field>>()

internal fun infoEyesFields(type: Class<*>): List<Field> = stringFields.getOrPut(type) {
    generateSequence(type) { it.superclass }.flatMap { it.declaredFields.asSequence() }
        .filter { !Modifier.isStatic(it.modifiers) && it.type == String::class.java }
        .onEach { it.isAccessible = true }
        .toList()
}

/** Blanks the identifiers of a stored or new [FOREGROUND_TASK] event before InfoEyes serializes it. */
internal fun scrubForegroundEvent(event: Any) {
    val fields = infoEyesFields(event.javaClass)
    if (fields.none { it.get(event) == FOREGROUND_TASK }) return
    for (field in fields) {
        val query = field.get(event) as? String ?: continue
        withoutForegroundQueryIds(query)?.let { field.set(event, it) }
    }
}

/**
 * Each time the app comes to the foreground, the main process's launch task and the DAU SDK report the Android ID, IMEI, Wi-Fi MAC,
 * OAID, DRM ID, local buvid and whether a VPN is on: to Neurons under [FOREGROUND_EVENTS], to InfoEyes as task
 * [FOREGROUND_TASK], and to BLog under [FOREGROUND_LOG_TAG], whose files the app can upload.
 *
 * The Neurons report gets a copy of its map without device identifiers or the VPN flag; the session ID, event and
 * timing still go, so the visit is still counted. The InfoEyes task gets the Android ID, IMEI and OAID blank. The log
 * line is dropped. Neurons events queued before the switch was on lose the identifiers when they are replayed. InfoEyes
 * events lose them when `InfoEyesEventV2.c` serializes them for the database, and rows saved earlier when
 * [INFO_EYES_UPLOAD] sends them, since it puts their query string in the body as it is. Request headers,
 * login, risk control and the push registration's own foreground report are left as they are.
 */
internal val foregroundPrivacy = Feature(
    key = Features.FOREGROUND_PRIVACY,
    tally = Tally.BLOCKS,
    title = "隐藏前台活跃统计的设备标识",
    category = Category.PRIVACY,
    topic = Topic.PRIVACY_STATISTICS,
    rules = listOf(
        // The launch task and the DAU SDK report through different overloads, which all end in this one.
        Rule.Method(NEURONS_REPORT_FULL) { call ->
            val extras = withoutForegroundIds(call.args[2], call.args[3]) ?: return@Method Outcome.Proceed
            Blocked.add(1)
            Outcome.Rewrite(call.args.toMutableList().also { it[3] = extras })
        },
        Rule.Method(INFO_EYES_REPORT, optional = true) { call ->
            val fields = withoutForegroundTaskIds(call.args[1], call.args[2]) ?: return@Method Outcome.Proceed
            Outcome.Rewrite(call.args.toMutableList().also { it[2] = fields })
        },
        Rule.Method(MethodRef(INFO_EYES_EVENT, "c"), optional = true) { call ->
            call.receiver?.let(::scrubForegroundEvent)
            Outcome.Watched
        },
        Rule.Method(INFO_EYES_UPLOAD, optional = true) { call ->
            (call.args[0] as? List<*>)?.forEach { event -> event?.let(::scrubForegroundEvent) }
            Outcome.Watched
        },
        replayRule(NEURON_EVENT_CTOR, ::withoutForegroundIds),
        replayRule(STORED_EVENT_CTOR, ::withoutForegroundIds),
        Rule.Method(MethodRef("tv.danmaku.android.log.BLog", "i", listOf("java.lang.String", "java.lang.String")), optional = true) { call ->
            if (call.args[0] == FOREGROUND_LOG_TAG) Outcome.Return(null) else Outcome.Proceed
        },
    ),
)
