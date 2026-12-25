package io.github.bilienhancer.core

private object MainListReply {
    const val REPLIES = 2
    const val UP_TOP = 4
    const val ADMIN_TOP = 5
    const val VOTE_TOP = 6
    const val NOTICE = 7
    const val CM = 11
    const val OPERATION = 13
    const val TOP_REPLIES = 14
    const val OPERATION_V2 = 17
    const val SUBJECT_TOP_CARDS = 28
    val COMMENTS = intArrayOf(REPLIES, TOP_REPLIES, UP_TOP, ADMIN_TOP, VOTE_TOP)
    val CLEARED = intArrayOf(CM, NOTICE, OPERATION, OPERATION_V2)
}

private object FoldListReply {
    const val REPLIES = 1
}

private object HotspotPageReply {
    const val REPLIES = 5
}

private object DetailListReply {
    const val ROOT = 3
}

private object SubjectTopCards {
    const val TYPE = 1
}

private object SubjectTopCardsType {
    const val CM = 3L
    const val OPERATION = 5L
}

private object ReplyInfo {
    const val ID = 2
    const val CONTENT = 12
    const val REPLY_CONTROL = 14
    const val TRANSLATED_CONTENT = 17
    val CONTENTS = intArrayOf(CONTENT, TRANSLATED_CONTENT)
}

private object ReplyControl {
    const val CM_RECOMMEND_COMPONENT = 29
}

private object ReplyContent {
    const val URLS = 5
}

private object ReplyUrlsEntry {
    const val VALUE = 2
}

private object ReplyUrl {
    const val EXTRA = 10
}

private object ReplyUrlExtra {
    const val GOODS_CM_CONTROL = 5
}

private fun isAdTopCard(card: ProtoMessage): Boolean {
    val type = card.varint(SubjectTopCards.TYPE)
    return type == SubjectTopCardsType.CM || type == SubjectTopCardsType.OPERATION
}

private fun isAdLink(url: ProtoMessage): Boolean =
    url.message(ReplyUrl.EXTRA)?.bool(ReplyUrlExtra.GOODS_CM_CONTROL) == true

private fun carriesAdLink(comment: ProtoMessage): Boolean =
    ReplyInfo.CONTENTS.any { field ->
        comment.messages(field).any { content ->
            content.messages(ReplyContent.URLS).any { entry -> entry.message(ReplyUrlsEntry.VALUE)?.let(::isAdLink) == true }
        }
    }

private fun countOnce(comment: ProtoMessage, seen: MutableSet<Long>) {
    val id = comment.varint(ReplyInfo.ID)
    if (id == null || seen.add(id)) Blocked.add(1)
}

private fun clearRecommendComponent(comment: ProtoMessage, seen: MutableSet<Long>? = null) {
    val removed = comment.message(ReplyInfo.REPLY_CONTROL)?.remove(ReplyControl.CM_RECOMMEND_COMPONENT) ?: 0
    if (removed == 0) return
    if (seen == null) Blocked.add(removed) else countOnce(comment, seen)
}

/** Drops the paid comments in [field], and the product cards of the rest. */
private fun dropAds(reply: ProtoMessage, field: Int, seen: MutableSet<Long>) {
    reply.removeIf(field) { comment -> carriesAdLink(comment).also { if (it) countOnce(comment, seen) } }
    reply.messages(field).forEach { clearRecommendComponent(it, seen) }
}

internal val replyAd = Feature(
    key = Features.REPLY_AD,
    tally = Tally.ITEMS,
    title = "屏蔽评论区广告",
    category = Category.COMMENTS,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("bilibili.main.community.reply.v1.Reply/MainList") { bytes ->
            ProtoMessage.edit(bytes) { reply ->
                MainListReply.CLEARED.forEach { Blocked.add(reply.remove(it)) }
                Blocked.add(reply.removeIf(MainListReply.SUBJECT_TOP_CARDS, ::isAdTopCard))
                val seen = HashSet<Long>()
                for (field in MainListReply.COMMENTS) dropAds(reply, field, seen)
            }
        },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/FoldList") { bytes ->
            ProtoMessage.edit(bytes) { dropAds(it, FoldListReply.REPLIES, HashSet()) }
        },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/HotspotPage") { bytes ->
            ProtoMessage.edit(bytes) { dropAds(it, HotspotPageReply.REPLIES, HashSet()) }
        },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/DetailList") { bytes ->
            ProtoMessage.edit(bytes) { reply ->
                reply.message(DetailListReply.ROOT)?.let(::clearRecommendComponent)
            }
        },
    ),
)
