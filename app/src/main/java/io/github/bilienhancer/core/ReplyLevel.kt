package io.github.bilienhancer.core

/** A comment without a `member` has no level to judge. A `member` without a level is Lv0, which proto3 leaves off the wire. The UP's own always stay. */
internal fun levelFilter(min: Int) = CommentFilter { comment, upMid ->
    val member = comment.message(CommentFields.MEMBER)
    val mid = comment.varint(CommentFields.MID)
    member == null || (mid != null && mid == upMid) || (member.varint(MemberFields.LEVEL) ?: 0L) >= min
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
        Rule.Moss("bilibili.main.community.reply.v1.Reply/MainList") { filterMainList(it, levelFilter(replyLevelMin.value), pinnedRoots = false) },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/DetailList") { filterDetailList(it, levelFilter(replyLevelMin.value)) },
    ),
)
