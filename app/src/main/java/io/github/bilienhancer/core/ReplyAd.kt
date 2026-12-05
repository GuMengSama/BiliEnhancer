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

private object SubjectTopCards {
    const val TYPE = 1
}

private object SubjectTopCardsType {
    const val CM = 3L
    const val OPERATION = 5L
}

private object ReplyInfo {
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
    (url.message(ReplyUrl.EXTRA)?.varint(ReplyUrlExtra.GOODS_CM_CONTROL) ?: 0L) != 0L

private fun carriesAdLink(comment: ProtoMessage): Boolean =
    ReplyInfo.CONTENTS.any { field ->
        comment.messages(field).any { content ->
            content.messages(ReplyContent.URLS).any { entry -> entry.message(ReplyUrlsEntry.VALUE)?.let(::isAdLink) == true }
        }
    }

private fun clearRecommendComponent(comment: ProtoMessage) {
    comment.message(ReplyInfo.REPLY_CONTROL)?.remove(ReplyControl.CM_RECOMMEND_COMPONENT)
}

internal val replyAd = Feature(
    key = Features.REPLY_AD,
    title = "屏蔽评论区广告",
    summary = "清除评论区顶部的广告、公告和运营条，移除置顶的广告与运营卡片，去掉评论挂的商品推荐，整条移除带商业链接的评论（多为 UP 主置顶的推广评论）；搜索关键词链接和其他评论照常显示，UP 主精选、投票、评分卡片保留。",
    category = Category.AD,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("bilibili.main.community.reply.v1.Reply/MainList") { bytes ->
            ProtoMessage.edit(bytes) { reply ->
                MainListReply.CLEARED.forEach(reply::remove)
                reply.removeIf(MainListReply.SUBJECT_TOP_CARDS, ::isAdTopCard)
                for (field in MainListReply.COMMENTS) {
                    reply.removeIf(field, ::carriesAdLink)
                    reply.messages(field).forEach(::clearRecommendComponent)
                }
            }
        },
    ),
)
