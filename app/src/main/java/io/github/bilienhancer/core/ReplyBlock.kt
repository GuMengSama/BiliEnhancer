package io.github.bilienhancer.core

/** A list of keywords and `/…/` regexes, and the comment text they are matched against. */
private class BlockList(key: String, title: String, hint: String, private val textOf: (ProtoMessage) -> String?) {
    val setting = LinesSetting(key, title, hint, invalid = { matcherOf(it) == null })
    private val compiled = CompiledMatchers(setting)

    /** A comment whose text is missing has nothing to judge and stays. */
    private fun filter(matchers: List<TextMatcher>) = CommentFilter { comment, _ ->
        val text = textOf(comment)
        text == null || matchers.none { it.matches(text) }
    }

    /** Reads the lines at call time. With no usable line [bytes] pass through unparsed. */
    private fun apply(bytes: ByteArray, walk: (ByteArray, CommentFilter) -> ByteArray): ByteArray {
        val matchers = compiled.matchers()
        return if (matchers.isEmpty()) bytes else walk(bytes, filter(matchers))
    }

    val rules = listOf(
        Rule.Moss("bilibili.main.community.reply.v1.Reply/MainList") { apply(it) { bytes, filter -> filterMainList(bytes, filter, pinnedRoots = true) } },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/DetailList") { apply(it, ::filterDetailList) },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/DialogList") { apply(it, ::filterDialogList) },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/FoldList") { apply(it, ::filterFoldList) },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/HotspotPage") { apply(it) { bytes, filter -> filterHotspotPage(bytes, filter, sparesUp = false) } },
    )
}

private val blockedNames = BlockList(
    "reply_block_names",
    "屏蔽的用户名",
    "用户名包含任一关键词即屏蔽，不分大小写；用 /…/ 包起来的一项按正则表达式匹配",
) { it.message(CommentFields.MEMBER)?.string(MemberFields.NAME) }

private val blockedWords = BlockList(
    "reply_block_words",
    "屏蔽的关键词",
    "评论内容包含任一关键词即屏蔽，不分大小写；用 /…/ 包起来的一项按正则表达式匹配",
) { it.message(CommentFields.CONTENT)?.string(ContentFields.MESSAGE) }

internal val replyBlock = Feature(
    key = Features.REPLY_BLOCK,
    tally = Tally.ITEMS,
    title = "按用户名屏蔽评论",
    summary = "支持 /…/ 正则",
    category = Category.COMMENTS,
    defaultOn = false,
    setting = blockedNames.setting,
    rules = blockedNames.rules,
)

internal val replyKeyword = Feature(
    key = Features.REPLY_KEYWORD,
    tally = Tally.ITEMS,
    title = "按关键词屏蔽评论",
    summary = "支持 /…/ 正则",
    category = Category.COMMENTS,
    defaultOn = false,
    setting = blockedWords.setting,
    rules = blockedWords.rules,
)
