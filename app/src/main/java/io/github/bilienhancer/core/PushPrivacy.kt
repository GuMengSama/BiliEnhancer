package io.github.bilienhancer.core

private const val BPUSH_NEURONS = "com.bilibili.lib.push.BPushNeurons"
private const val BPUSH_LOG = "com.bilibili.lib.push.BPushLog"
private val PUSH_STRINGS = listOf("java.lang.String", "java.lang.String")

/** The keys the push SDK's statistics carry the vendor push token under. */
private val TOKEN_KEYS = setOf("token", "device_token")

/**
 * The push statistics that carry the token: the local token check (`token`), the device info report (`token`, copied
 * from `device_token`) and the registration event track (`device_token`).
 */
private val TOKEN_EVENTS = setOf("infra.push.local.token", "push.sdk.device-info.sys", "infra.push.event.track")

/** The extras of a [TOKEN_EVENTS] statistic without the token. Null when there is nothing to take out. */
internal fun withoutPushToken(event: Any?, extras: Any?): Map<*, *>? {
    if (event !in TOKEN_EVENTS || extras !is Map<*, *> || extras.keys.none { it in TOKEN_KEYS }) return null
    return LinkedHashMap(extras).apply { keys.removeAll(TOKEN_KEYS) }
}

/** A rule that hands `BPushNeurons` [withoutPushToken]'s extras: the event is argument [event], the extras the one after it. */
private fun pushTokenRule(target: MethodRef, event: Int) = Rule.Method(target) { call ->
    val extras = withoutPushToken(call.args[event], call.args[event + 1]) ?: return@Method Outcome.Proceed
    Blocked.add(1)
    Outcome.Rewrite(call.args.toMutableList().also { it[event + 1] = extras })
}

/**
 * Push log lines, by the tag `BPushLog` gets before it adds its `PUSH_LG_` prefix, that carry the token: after one of
 * these prefixes, or anywhere as one of the `key: value` or `key = value` pairs a report line lists.
 */
private val TOKEN_LOG_PREFIXES = mapOf(
    "HonorPushRegistry" to listOf("getPushToken onSuccess token :: "),
    "PushDemoLog" to listOf("HmsInstanceId onToken called "),
    "HuaweiPushRegistry" to listOf("HmsInstanceId from  hwPushOpt ", "HmsInstanceId getToken HCM "),
    "PushMessageReceiver" to listOf("vivo push registerId maybe changed regId:"),
    "MiMessageReceiver" to listOf("onReceiveRegisterResult: "),
)
private val TOKEN_LOG_PAIRS = mapOf(
    "BPushReportHelper" to listOf(", device_token: "),
    "BPushTrackT" to listOf(" \ntoken = ", " \ndevice_token = "),
)

private fun dropTokenLogLine(call: Call): Outcome {
    val line = call.args[1] as? String ?: return Outcome.Proceed
    val tag = call.args[0]
    val leaks = TOKEN_LOG_PREFIXES[tag]?.any(line::startsWith) == true || TOKEN_LOG_PAIRS[tag]?.any(line::contains) == true
    return if (leaks) Outcome.Return(null) else Outcome.Proceed
}

/**
 * The push SDK reports the vendor token beside registration: `BPushNeurons.report` and `trackT` send it with
 * [TOKEN_EVENTS], and `BPushLog` writes it into BLog files the app can upload. The statistics get a copy of their extras
 * without [TOKEN_KEYS]; the SDK's own map, which `/x/push/token` sends next, is left as it is. Events queued before the
 * feature was on are replayed through [NEURON_EVENT_CTOR] and lose the token there; the row on disk stays. Registration
 * with `/x/push/token`, the click report and notifications keep the token.
 */
internal val pushPrivacy = Feature(
    key = Features.PUSH_PRIVACY,
    tally = Tally.BLOCKS,
    title = "限制推送标识上报",
    summary = "推送通知照常",
    category = Category.PRIVACY,
    topic = Topic.PRIVACY_STATISTICS,
    subprocesses = setOf(Contract.PUSH_PROCESS),
    rules = listOf(
        pushTokenRule(MethodRef(BPUSH_NEURONS, "report", listOf("boolean", "int", "java.lang.String", "java.util.Map")), event = 2),
        pushTokenRule(MethodRef(BPUSH_NEURONS, "trackT", listOf("boolean", "java.lang.String", "java.util.Map")), event = 1),
        replayRule(NEURON_EVENT_CTOR, ::withoutPushToken),
        replayRule(STORED_EVENT_CTOR, ::withoutPushToken),
        replayRule(KMP_STORED_EVENT_CTOR, ::withoutPushToken),
    ) + listOf("d", "e", "i", "w").map { level ->
        Rule.Method(MethodRef(BPUSH_LOG, level, PUSH_STRINGS), optional = true, decide = ::dropTokenLogLine)
    },
)
