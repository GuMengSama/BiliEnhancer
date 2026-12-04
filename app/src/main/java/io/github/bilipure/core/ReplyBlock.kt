package io.github.bilipure.core

private val blockedNames = LinesSetting("reply_block_names", "屏蔽的用户名", "每行一个关键词，用户名包含它即屏蔽")

/** A comment without a `member`, or a `member` without a name, has no name to judge and stays. */
private fun nameFilter(keywords: List<String>) = CommentFilter { comment, _ ->
    val name = comment.message(CommentFields.MEMBER)?.string(MemberFields.NAME)
    name == null || keywords.none { name.contains(it, ignoreCase = true) }
}

/** Reads the keywords at call time. With none listed [bytes] pass through unparsed. */
private fun blockListed(bytes: ByteArray, walk: (ByteArray, CommentFilter) -> ByteArray): ByteArray {
    val keywords = blockedNames.value
    return if (keywords.isEmpty()) bytes else walk(bytes, nameFilter(keywords))
}

internal val replyBlock = Feature(
    key = Features.REPLY_BLOCK,
    title = "按用户名屏蔽评论",
    summary = "隐藏用户名包含所列关键词的用户发的评论、楼中楼回复和「查看对话」里的回复，置顶评论和 UP 主的评论也不例外，关键词不分大小写。",
    category = Category.MISC,
    defaultOn = true,
    setting = blockedNames,
    rules = listOf(
        Rule.Moss("bilibili.main.community.reply.v1.Reply/MainList") { blockListed(it) { bytes, filter -> filterMainList(bytes, filter, pinnedRoots = true) } },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/DetailList") { blockListed(it, ::filterDetailList) },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/DialogList") { blockListed(it, ::filterDialogList) },
    ),
)
