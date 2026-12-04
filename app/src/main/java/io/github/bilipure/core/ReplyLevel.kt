package io.github.bilipure.core

private object ReplyListFields {
    const val REPLIES = 2
    const val SUBJECT_CONTROL = 3
    const val UP_TOP = 4
    const val ADMIN_TOP = 5
    const val VOTE_TOP = 6
    const val TOP_REPLIES = 14
    val PINNED = intArrayOf(UP_TOP, ADMIN_TOP, VOTE_TOP, TOP_REPLIES)
}

private object DetailListFields {
    const val SUBJECT_CONTROL = 2
    const val ROOT = 3
}

private object CommentFields {
    const val REPLIES = 1
    const val MID = 5
    const val MEMBER = 13
}

private object MemberFields {
    const val LEVEL = 5
}

private object SubjectControlFields {
    const val UP_MID = 1
}

/** A comment without a `member` has no level to judge. A `member` without a level is Lv0, which proto3 leaves off the wire. */
private fun levelOk(comment: ProtoMessage, min: Int, upMid: Long?): Boolean {
    val member = comment.message(CommentFields.MEMBER) ?: return true
    val mid = comment.varint(CommentFields.MID)
    if (mid != null && mid == upMid) return true
    return (member.varint(MemberFields.LEVEL) ?: 0L) >= min
}

private fun filterSubReplies(comment: ProtoMessage, min: Int, upMid: Long?) {
    comment.removeIf(CommentFields.REPLIES) { !levelOk(it, min, upMid) }
}

/** Drops the root comments below Lv[min] and, in every kept comment, the sub-replies below it. Pinned comments stay. The UP's own always stay. */
internal fun filterMainListByLevel(bytes: ByteArray, min: Int): ByteArray =
    ProtoMessage.edit(bytes) { reply ->
        val upMid = reply.message(ReplyListFields.SUBJECT_CONTROL)?.varint(SubjectControlFields.UP_MID)
        reply.removeIf(ReplyListFields.REPLIES) { !levelOk(it, min, upMid) }
        for (field in intArrayOf(ReplyListFields.REPLIES, *ReplyListFields.PINNED)) {
            reply.messages(field).forEach { filterSubReplies(it, min, upMid) }
        }
    }

/** Keeps the root of a comment thread and drops the replies below Lv[min] under it. */
internal fun filterDetailListByLevel(bytes: ByteArray, min: Int): ByteArray =
    ProtoMessage.edit(bytes) { reply ->
        val upMid = reply.message(DetailListFields.SUBJECT_CONTROL)?.varint(SubjectControlFields.UP_MID)
        reply.message(DetailListFields.ROOT)?.let { filterSubReplies(it, min, upMid) }
    }

private val replyLevelMin = IntSetting("reply_level_min", "最低等级", 1..6, 3) { "Lv$it" }

internal val replyLevel = Feature(
    key = Features.REPLY_LEVEL,
    title = "评论最低等级",
    summary = "只显示等级不低于所选等级的用户发的评论和楼中楼回复，UP 主本人的评论和置顶评论始终显示，「查看对话」页不过滤。",
    category = Category.MISC,
    defaultOn = false,
    setting = replyLevelMin,
    rules = listOf(
        Rule.Moss("bilibili.main.community.reply.v1.Reply/MainList") { filterMainListByLevel(it, replyLevelMin.value) },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/DetailList") { filterDetailListByLevel(it, replyLevelMin.value) },
    ),
)
