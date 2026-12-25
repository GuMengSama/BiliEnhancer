package io.github.bilienhancer.core

private const val NEURONS = "com.bilibili.lib.neuron.api.Neurons"

/**
 * The share panel's private-message contact row: each contact's exposure, the "more" tile's exposure and click, a
 * contact's select and cancel, and the send. All build their maps from the share's bundle (`oqr2`, `jqv0`, `uov0` in 9.23).
 */
private val SHARE_CONTACT_EVENTS = setOf(
    "main.public-community.share.im-up-avatar.show",
    "main.public-community.share.im-up-avatar-more.show",
    "main.public-community.share.im-up-avatar-more.click",
    "main.public-community.share.im-up-avatar-btn.click",
    "main.public-community.share.im-up-avatar.click",
)

/** The contact's mid, the mids sent to, and the share session that ties them to the share. */
private val SHARE_CONTACT_KEYS = setOf("upmid", "upmid_list", "share_session_id")

/** A copy of a [SHARE_CONTACT_EVENTS] map without [SHARE_CONTACT_KEYS]. Null for other events or a map without them. */
internal fun withoutShareContact(event: Any?, extras: Any?): Map<*, *>? {
    if (event !in SHARE_CONTACT_EVENTS || extras !is Map<*, *> || extras.keys.none { it in SHARE_CONTACT_KEYS }) return null
    return LinkedHashMap(extras).apply { keys.removeAll(SHARE_CONTACT_KEYS) }
}

private fun shareContactRule(target: MethodRef) = Rule.Method(target) { call ->
    val extras = withoutShareContact(call.args[1], call.args[2]) ?: return@Method Outcome.Proceed
    Blocked.add(1)
    Outcome.Rewrite(call.args.toMutableList().also { it[2] = extras })
}

/**
 * The share panel's contact row reports which contacts it showed, which one was picked or dropped and who the share
 * was sent to, each with the share session. Those maps lose the mids and the session as they are reported; the
 * share's content, position and scene still go. Rows queued before the switch was on lose them when either queue
 * replays them. The private message itself, the contact list and the share are left alone. A block counts a rewritten
 * report; replays do not count, since a row can be replayed more than once.
 */
internal val shareContactPrivacy = Feature(
    key = Features.SHARE_CONTACT_PRIVACY,
    tally = Tally.BLOCKS,
    title = "隐藏分享面板的私信联系人统计",
    category = Category.PRIVACY,
    topic = Topic.PRIVACY_SHARE,
    rules = listOf(
        shareContactRule(MethodRef(NEURONS, "reportClick", listOf("boolean", "java.lang.String", "java.util.Map"))),
        // `reportExposure(boolean, String, Map)` reaches this one through its default overload.
        shareContactRule(MethodRef(NEURONS, "reportExposure", listOf("boolean", "java.lang.String", "java.util.Map", "java.util.List"))),
        replayRule(NEURON_EVENT_CTOR, ::withoutShareContact),
        replayRule(STORED_EVENT_CTOR, ::withoutShareContact),
        replayRule(KMP_STORED_EVENT_CTOR, ::withoutShareContact),
    ),
)
