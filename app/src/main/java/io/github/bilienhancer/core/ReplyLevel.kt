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
    tally = Tally.ITEMS,
    title = "评论最低等级",
    summary = "保留 UP 主和置顶评论",
    category = Category.COMMENTS,
    defaultOn = false,
    setting = replyLevelMin,
    rules = listOf(
        Rule.Moss("bilibili.main.community.reply.v1.Reply/MainList") { filterMainList(it, levelFilter(replyLevelMin.value), pinnedRoots = false) },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/DetailList") { filterDetailList(it, levelFilter(replyLevelMin.value)) },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/FoldList") { filterFoldList(it, levelFilter(replyLevelMin.value)) },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/HotspotPage") { filterHotspotPage(it, levelFilter(replyLevelMin.value), sparesUp = true) },
    ),
)
