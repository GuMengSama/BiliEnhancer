package io.github.bilienhancer.core

/** One parsed line: whether [text] is one the line blocks. */
private fun interface TextMatcher {
    fun matches(text: String): Boolean
}

/**
 * A line wrapped in slashes, with something between them, is a regex searched in the text, case-insensitively. Any
 * other line is a keyword the text contains. Null for a regex that does not compile.
 */
private fun matcherOf(line: String): TextMatcher? {
    if (line.length < 3 || !line.startsWith('/') || !line.endsWith('/')) return TextMatcher { it.contains(line, ignoreCase = true) }
    val regex = try {
        Regex(line.substring(1, line.length - 1), RegexOption.IGNORE_CASE)
    } catch (_: IllegalArgumentException) {
        return null
    }
    return TextMatcher { regex.containsMatchIn(it) }
}

private class Compiled(val source: List<String>, val matchers: List<TextMatcher>)

/** A list of keywords and `/…/` regexes, and the comment text they are matched against. */
private class BlockList(key: String, title: String, hint: String, private val textOf: (ProtoMessage) -> String?) {
    val setting = LinesSetting(key, title, hint, invalid = { matcherOf(it) == null })

    /** The last list [setting] held, compiled. [Config] replaces the list on a change, so its identity says when to recompile. */
    @Volatile private var compiled = Compiled(emptyList(), emptyList())

    private fun matchers(): List<TextMatcher> {
        val lines = setting.value
        val last = compiled
        if (last.source === lines) return last.matchers
        return Compiled(lines, lines.mapNotNull(::matcherOf)).also { compiled = it }.matchers
    }

    /** A comment whose text is missing has nothing to judge and stays. */
    private fun filter(matchers: List<TextMatcher>) = CommentFilter { comment, _ ->
        val text = textOf(comment)
        text == null || matchers.none { it.matches(text) }
    }

    /** Reads the lines at call time. With no usable line [bytes] pass through unparsed. */
    private fun apply(bytes: ByteArray, walk: (ByteArray, CommentFilter) -> ByteArray): ByteArray {
        val matchers = matchers()
        return if (matchers.isEmpty()) bytes else walk(bytes, filter(matchers))
    }

    val rules = listOf(
        Rule.Moss("bilibili.main.community.reply.v1.Reply/MainList") { apply(it) { bytes, filter -> filterMainList(bytes, filter, pinnedRoots = true) } },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/DetailList") { apply(it, ::filterDetailList) },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/DialogList") { apply(it, ::filterDialogList) },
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
    title = "按用户名屏蔽评论",
    summary = "按关键词或 /…/ 正则屏蔽对应用户名的全部评论。",
    category = Category.COMMENTS,
    defaultOn = false,
    setting = blockedNames.setting,
    rules = blockedNames.rules,
)

internal val replyKeyword = Feature(
    key = Features.REPLY_KEYWORD,
    title = "按关键词屏蔽评论",
    summary = "按关键词或 /…/ 正则屏蔽内容匹配的评论。",
    category = Category.COMMENTS,
    defaultOn = false,
    setting = blockedWords.setting,
    rules = blockedWords.rules,
)
