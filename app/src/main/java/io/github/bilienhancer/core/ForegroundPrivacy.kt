package io.github.bilienhancer.core

import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

private const val INFO_EYES_MANAGER = "com.bilibili.lib.infoeyes.InfoEyesManager"
private const val INFO_EYES_EVENT = "com.bilibili.lib.infoeyes.v2.InfoEyesEventV2"

/** Every InfoEyes task is reported here: (force, task, fields). */
internal val INFO_EYES_REPORT = MethodRef(INFO_EYES_MANAGER, "report2", listOf("boolean", "java.lang.String", Array<String>::class.java.name))

/**
 * What the public fields of every event come from: the KMP engine reads them here, the old engine from
 * `NeuronRuntimeHelper`. They hold the OAID as `pub_oaid`.
 */
internal val KMP_PUBLIC_FIELDS = MethodRef("n032\$a", "c")
internal val NEURON_PUBLIC_FIELDS = MethodRef("com.bilibili.lib.neuron.util.NeuronRuntimeHelper", "publicExtendFiled")

/** The copy every event of the old engine takes of its fields, new or stored. `neuron.use_core` decides whether it runs. */
internal val NEURON_EVENT_FIELDS = MethodRef("com.bilibili.lib.neuron.internal.model.NeuronEvent", "a", listOf("java.util.Map"))

private const val TEXT = "java.lang.String"

/**
 * The player reports each play and, while it plays, how far it got in requests of their own, `x/report/click/android2` and
 * `x/report/heartbeat/mobile`, which keep the watch history. The KMP player starts both from this map; the old one builds
 * this map for the second. Both have the OAID, which is empty where the phone has none.
 */
internal val PLAY_REPORT = MethodRef("kntr.common.dionysus.vod.common.reporting.VideoReportRequestKt", "a")
internal val HEARTBEAT_CTOR = MethodRef(
    "tv.danmaku.biliplayerimpl.report.heartbeat.HeartbeatParams", "<init>",
    listOf("long", TEXT, "long", "long", "long", TEXT, "long", TEXT, "int", "int", "long", "long", "long", "long", TEXT, "int", "long", "long", "int") +
        List(5) { TEXT } + listOf("long", "int", "long", "long") + List(6) { TEXT } + listOf("boolean", "boolean", "java.util.Map"),
)

private const val OAID = "oaid"

/**
 * The names a device identifier goes by in the statistics: Android ID (`openudid` too), IMEI (`idfa` too), the advertising
 * IDs, SIM, network addresses, DRM ID and the Buvids. Each was looked up in the dex and means the same in every event
 * that has it. `ssid` (a course), `device_id` (the TV cast to), `deviceId`, `did`, `sn`, `adid` (an ad) and `guid`
 * (a play or live session) do not, so they are left alone or listed in [EVENT_ID_KEYS].
 */
private val STATISTICS_ID_KEYS = setOf(
    "android_id", "androidId", "androidid", "openudid", "udid",
    "imei", "imei_md5", "idfa", "idfv", "imsi", "iccid",
    "oaid", "oaid_direct", "pub_oaid", "vaid", "aaid", "gadid",
    "mac", "wifimac", "btmac", "bssid",
    "drmid", "drmId", "wp_drmId",
    "local_buvid", "buvid_local", "buvid3", "buvid_fp", "deviceid_fp",
)

/** The keys that tell the device, or whether it uses a VPN, only in these events. */
private val EVENT_ID_KEYS = mapOf(
    "app.active.startup-infra.sys" to listOf("is_open_vpn"),
    "app.active.startup-copy.sys" to listOf("is_open_vpn"),
    "infra.ids" to listOf("guest_id"),
    "app.active.devicefingerprint.sys" to listOf("serial", "guid"),
)

/** The login credential in an address, which may stand encoded, even twice, in another one. */
private val LOGIN_KEY = Regex("(access_key(?:=|%(?:25)*3D))[\\w.~*-]+", RegexOption.IGNORE_CASE)

private fun withoutLoginKey(value: Any?): Any? =
    if (value is String && value.contains("access_key", ignoreCase = true)) value.replace(LOGIN_KEY, "$1") else value

/**
 * A copy of [extras] without device identifiers and login credentials, or null when it has none. The host map is never
 * changed, but the host may still be filling it on another thread. One that never holds still for a copy is left out whole.
 */
internal fun withoutStatisticsIds(event: Any?, extras: Any?): Map<*, *>? {
    if (extras !is Map<*, *>) return null
    val own = EVENT_ID_KEYS[event].orEmpty()
    repeat(3) {
        try {
            val clean = LinkedHashMap<Any?, Any?>()
            var found = false
            for ((key, value) in extras) {
                if (key in STATISTICS_ID_KEYS || key in own) {
                    found = true
                } else {
                    clean[key] = withoutLoginKey(value).also { if (it != value) found = true }
                }
            }
            return clean.takeIf { found }
        } catch (_: ConcurrentModificationException) {
        }
    }
    return LinkedHashMap<Any?, Any?>()
}

/** An InfoEyes task has no key names: how many fields it has, which are device identifiers, and what the first says if other events share the task. */
private class TaskIds(val size: Int, vararg val ids: Int, val first: String? = null) {
    fun covers(field: Any?) = first == null || field == first
}

/** The InfoEyes twins of the foreground, startup, use time and fingerprint events. */
private val TASK_IDS = mapOf(
    // event, "show", Android ID, IMEI, session, OAID
    "000225" to TaskIds(6, 2, 3, 5, first = "app.active.startup-copy.sys"),
    // "1", time since the last run, Android ID, IMEI, MAC, "", "", "", OAID, "", DRM ID, Buvid
    "000586" to TaskIds(12, 2, 3, 4, 8, 10, 11),
    // session, start, end, duration, Android ID, IMEI, MAC, whether a cold start, "", "", "", "", OAID, DRM ID
    "000093" to TaskIds(14, 4, 5, 6, 12, 13),
    // Android ID, serial, GUID
    "000773" to TaskIds(3, 0, 1, 2),
)

/** The fields of an InfoEyes task with its identifiers blank. Null when it is another task or already blank. */
internal fun withoutTaskIds(task: Any?, fields: Any?): Array<String?>? {
    val known = TASK_IDS[task] ?: return null
    if (fields !is Array<*> || fields.size != known.size || !known.covers(fields[0]) || known.ids.all { fields[it].isNullOrBlankString() }) return null
    return Array(fields.size) { i -> if (i in known.ids) "" else fields[i] as String? }
}

/** A stored query string, the public fields and then the task's own joined by `|`, with the task's identifiers blank. */
internal fun withoutQueryIds(task: String, query: String): String? {
    val known = TASK_IDS[task] ?: return null
    val parts = query.split('|').toMutableList()
    val start = parts.size - known.size
    if (start <= 0 || !known.covers(parts[start]) || known.ids.all { parts[start + it].isEmpty() }) return null
    known.ids.forEach { parts[start + it] = "" }
    return parts.joinToString("|")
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

/** Blanks the identifiers of a stored or new [TASK_IDS] event before InfoEyes serializes it. */
internal fun scrubInfoEyesIds(event: Any) {
    val fields = infoEyesFields(event.javaClass)
    val task = fields.firstNotNullOfOrNull { field -> (field.get(event) as? String)?.takeIf(TASK_IDS::containsKey) } ?: return
    for (field in fields) {
        val query = field.get(event) as? String ?: continue
        withoutQueryIds(task, query)?.let { field.set(event, it) }
    }
}

/** The log lines that write a whole map of identifiers to BLog, whose files the app can upload: tag and how the text starts. */
private fun logsDeviceIds(tag: Any?, text: Any?): Boolean = when (tag) {
    "reportForeground", "report start up" -> true
    "APP-TRACER" -> text is String && text.startsWith("report duration is")
    else -> false
}

/**
 * Many statistics events carry device identifiers: the player, page views, startup, use time, install source, and
 * `infra.ids`, which has them all. On top of that the engine adds the OAID to every event as `pub_oaid`.
 *
 * Every event is still sent, from a copy of its map without [STATISTICS_ID_KEYS]; the two foreground events also lose the
 * VPN flag, and an address in any value its `access_key`, the login credential. `Neurons.report` is caught where all its overloads end, everything else (clicks, page views, exposures, the
 * player, `KNeuron`) in the constructor of the event it becomes, and the public fields where the engine reads them. The
 * constructors also clean rows queued before the switch was on. A block counts a new event that had identifiers of its
 * own, not the public OAID, which is on all of them.
 *
 * InfoEyes sends some of the same events as tasks without key names ([TASK_IDS]). They lose the identifiers when they are
 * reported, when `InfoEyesEventV2.c` serializes them for the database, and when [INFO_EYES_UPLOAD] sends saved rows. The
 * log lines with the same maps are dropped. The player's own reports ([PLAY_REPORT]) go without the OAID too. The public
 * header (account and Buvid), other request headers, login, risk control and the push registration's own foreground report
 * are left as they are.
 */
internal val foregroundPrivacy = Feature(
    key = Features.FOREGROUND_PRIVACY,
    tally = Tally.BLOCKS,
    title = "隐藏统计里的设备标识",
    category = Category.PRIVACY,
    topic = Topic.PRIVACY_STATISTICS,
    subprocesses = Contract.SUPPORTED_SUBPROCESSES,
    rules = listOf(
        Rule.Method(NEURONS_REPORT_FULL) { call ->
            val extras = withoutStatisticsIds(call.args[2], call.args[3]) ?: return@Method Outcome.Proceed
            Blocked.add(1)
            Outcome.Rewrite(call.args.toMutableList().also { it[3] = extras })
        },
        replayRule(KMP_EVENT_CTOR) { event, extras -> withoutStatisticsIds(event, extras)?.also { Blocked.add(1) } },
        Rule.Method(NEURON_EVENT_FIELDS, optional = true) { call ->
            withoutStatisticsIds(null, call.args[0])?.let { Outcome.Rewrite(listOf(it)) } ?: Outcome.Proceed
        },
        // The KMP engine of 9.21 adds no public fields to its events.
        Rule.Method(KMP_PUBLIC_FIELDS, versions = Versions(since = 9_220_000)) { Outcome.Transform { withoutStatisticsIds(null, it) ?: it } },
        Rule.Method(NEURON_PUBLIC_FIELDS, optional = true) { Outcome.Transform { withoutStatisticsIds(null, it) ?: it } },
        replayRule(NEURON_EVENT_CTOR, ::withoutStatisticsIds),
        replayRule(STORED_EVENT_CTOR, ::withoutStatisticsIds),
        replayRule(KMP_STORED_EVENT_CTOR, ::withoutStatisticsIds),
        Rule.Method(PLAY_REPORT, optional = true) {
            Outcome.Transform { params -> if (params is Map<*, *> && params[OAID] != "") params + (OAID to "") else params }
        },
        Rule.Method(HEARTBEAT_CTOR, optional = true) { call ->
            // The map refuses `put`, and its own `putParams` can be renamed.
            @Suppress("UNCHECKED_CAST")
            Outcome.After { (call.receiver as MutableMap<String, String>).replaceAll { name, value -> if (name == OAID) "" else value } }
        },
        Rule.Method(INFO_EYES_REPORT, optional = true) { call ->
            val fields = withoutTaskIds(call.args[1], call.args[2]) ?: return@Method Outcome.Proceed
            Outcome.Rewrite(call.args.toMutableList().also { it[2] = fields })
        },
        Rule.Method(MethodRef(INFO_EYES_EVENT, "c"), optional = true) { call ->
            call.receiver?.let(::scrubInfoEyesIds)
            Outcome.Watched
        },
        Rule.Method(INFO_EYES_UPLOAD, optional = true) { call ->
            (call.args[0] as? List<*>)?.forEach { event -> event?.let(::scrubInfoEyesIds) }
            Outcome.Watched
        },
        Rule.Method(MethodRef("tv.danmaku.android.log.BLog", "i", listOf("java.lang.String", "java.lang.String")), optional = true) { call ->
            if (logsDeviceIds(call.args[0], call.args[1])) Outcome.Return(null) else Outcome.Proceed
        },
    ),
)
