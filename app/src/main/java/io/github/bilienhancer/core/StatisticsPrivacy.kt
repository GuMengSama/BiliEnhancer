package io.github.bilienhancer.core


private const val INFO_EYES_EVENT_V2 = "com.bilibili.lib.infoeyes.v2.InfoEyesEventV2"

/**
 * InfoEyes' only HTTP sender, R8-named `com.bilibili.lib.infoeyes.c.a(List)` in 9.21 and 9.23. Every event bound for
 * `data.bilibili.com/vv/app` passes it: forced ones straight from memory, the rest read back from the database.
 */
internal val INFO_EYES_UPLOAD = MethodRef("com.bilibili.lib.infoeyes.c", "a", listOf("java.util.List"))

/**
 * The public prefix `OperatingDataPublicQueryString2` puts before every V2 event's fields: `mid|version|network|simOperator`.
 * The MID is digits or empty, the operator the SIM's MCC+MNC or empty.
 */
private val PUBLIC_PREFIX = Regex("""^(\d*)\|(\d[^|]*)\|(-?\d+)\|(\d*)(?=\||$)""")

/** The keys of the legacy V1 public string `mid=…&ver=…&net=…&oid=…` that identify the account and the SIM operator. */
private val LEGACY_KEYS = setOf("mid", "oid")

/** A V2 query string with the MID and SIM operator blank and every `|` kept. Null when it is not one or has nothing to blank. */
internal fun withoutInfoEyesPublicIds(query: String): String? {
    val match = PUBLIC_PREFIX.find(query) ?: return null
    val (mid, version, network, operator) = match.destructured
    if (mid.isEmpty() && operator.isEmpty()) return null
    return "|$version|$network|" + query.substring(match.range.last + 1)
}

/** A V1 `public_query_string` with `mid` and `oid` blank. Null when it is not one or has nothing to blank. */
internal fun withoutInfoEyesLegacyPublicIds(query: String): String? {
    if (!query.startsWith("mid=") || "&ver=" !in query) return null
    val pairs = query.split('&')
    if (pairs.none { it.substringBefore('=') in LEGACY_KEYS && it.length > it.indexOf('=') + 1 }) return null
    return pairs.joinToString("&") { pair -> pair.substringBefore('=').let { key -> if (key in LEGACY_KEYS) "$key=" else pair } }
}

/** Blanks the MID and SIM operator of a V2 query string or a V1 public string in [event], in place. Whether it changed. */
internal fun scrubInfoEyesPublicIds(event: Any): Boolean {
    var changed = false
    for (field in infoEyesFields(event.javaClass)) {
        val value = field.get(event) as? String ?: continue
        val clean = withoutInfoEyesPublicIds(value) ?: withoutInfoEyesLegacyPublicIds(value) ?: continue
        field.set(event, clean)
        changed = true
    }
    return changed
}

/**
 * InfoEyes, the legacy behavior statistics at `data.bilibili.com/vv/app`, starts every event's query string with the
 * logged-in MID and the SIM operator. Its tasks are page views, clicks and shares; nothing the app needs reads them back.
 *
 * The upload blanks both in each event before the body is built, so forced events, events queued in memory and rows
 * saved before the switch was on all go without them; an event that fails to send is stored again already blank. A V2
 * event also loses them when `InfoEyesEventV2.c` serializes it for the database, so new rows rest without them. The
 * separators, app version and network type stay, and so does the task's own data, so the server parses the event as
 * before. [foregroundPrivacy] blanks the device IDs further along the same string; each leaves the other's part alone.
 *
 * Neurons is left as it is. Its `PublicHeader` carries the same MID and operator, but every Neurons event shares it, with
 * no line between statistics and the events other systems consume, and one feature cannot tell them apart. Request
 * headers, login, risk control and the account are untouched.
 */
internal val statisticsPrivacy = Feature(
    key = Features.STATISTICS_PRIVACY,
    tally = Tally.BLOCKS,
    title = "隐藏行为统计的账号与运营商",
    summary = "旧版行为统计（InfoEyes）不再附带登录账号 MID 和 SIM 运营商，已排队和发送失败重试的也一样。版本、网络类型和统计内容照常，Neurons、请求头、登录和风控不受影响。",
    category = Category.PRIVACY,
    rules = listOf(
        Rule.Method(INFO_EYES_UPLOAD) { call ->
            val events = call.args[0] as? List<*> ?: return@Method Outcome.Proceed
            Blocked.add(events.count { it != null && scrubInfoEyesPublicIds(it) })
            Outcome.Watched
        },
        Rule.Method(MethodRef(INFO_EYES_EVENT_V2, "c"), optional = true) { call ->
            if (call.receiver?.let(::scrubInfoEyesPublicIds) == true) Blocked.add(1)
            Outcome.Watched
        },
    ),
)
