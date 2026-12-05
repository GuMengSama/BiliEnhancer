package io.github.bilienhancer.core

/** One parsed line: whether [name] is one the line blocks. */
private fun interface NameMatcher {
    fun matches(name: String): Boolean
}

/**
 * A line wrapped in slashes, with something between them, is a regex searched in the name, case-insensitively. Any
 * other line is a keyword the name contains. Null for a regex that does not compile.
 */
private fun matcherOf(line: String): NameMatcher? {
    if (line.length < 3 || !line.startsWith('/') || !line.endsWith('/')) return NameMatcher { it.contains(line, ignoreCase = true) }
    val regex = try {
        Regex(line.substring(1, line.length - 1), RegexOption.IGNORE_CASE)
    } catch (_: IllegalArgumentException) {
        return null
    }
    return NameMatcher { regex.containsMatchIn(it) }
}

private val blockedNames = LinesSetting(
    "reply_block_names",
    "屏蔽的用户名",
    "每行一个关键词，用户名包含它即屏蔽；用 /…/ 包起来的一行按正则表达式匹配",
    invalid = { matcherOf(it) == null },
)

private class Compiled(val source: List<String>, val matchers: List<NameMatcher>)

/** The last list [blockedNames] held, compiled. [Config] replaces the list on a change, so its identity says when to recompile. */
@Volatile private var compiled = Compiled(emptyList(), emptyList())

private fun matchersOf(lines: List<String>): List<NameMatcher> {
    val last = compiled
    if (last.source === lines) return last.matchers
    return Compiled(lines, lines.mapNotNull(::matcherOf)).also { compiled = it }.matchers
}

/** A comment without a `member`, or a `member` without a name, has no name to judge and stays. */
private fun nameFilter(matchers: List<NameMatcher>) = CommentFilter { comment, _ ->
    val name = comment.message(CommentFields.MEMBER)?.string(MemberFields.NAME)
    name == null || matchers.none { it.matches(name) }
}

/** Reads the lines at call time. With no usable line [bytes] pass through unparsed. */
private fun blockListed(bytes: ByteArray, walk: (ByteArray, CommentFilter) -> ByteArray): ByteArray {
    val matchers = matchersOf(blockedNames.value)
    return if (matchers.isEmpty()) bytes else walk(bytes, nameFilter(matchers))
}

internal val replyBlock = Feature(
    key = Features.REPLY_BLOCK,
    title = "按用户名屏蔽评论",
    summary = "隐藏用户名包含所列关键词的用户发的评论、楼中楼回复和「查看对话」里的回复，置顶评论和 UP 主的评论也不例外，关键词不分大小写，也可写 /…/ 正则行。",
    category = Category.MISC,
    defaultOn = false,
    setting = blockedNames,
    rules = listOf(
        Rule.Moss("bilibili.main.community.reply.v1.Reply/MainList") { blockListed(it) { bytes, filter -> filterMainList(bytes, filter, pinnedRoots = true) } },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/DetailList") { blockListed(it, ::filterDetailList) },
        Rule.Moss("bilibili.main.community.reply.v1.Reply/DialogList") { blockListed(it, ::filterDialogList) },
    ),
)
