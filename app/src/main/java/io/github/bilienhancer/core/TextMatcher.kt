package io.github.bilienhancer.core

/** One parsed line: whether [text] is one the line blocks. */
internal fun interface TextMatcher {
    fun matches(text: String): Boolean
}

/**
 * A line wrapped in slashes, with something between them, is a regex searched in the text, case-insensitively. Any
 * other line is a keyword the text contains. Null for a regex that does not compile.
 */
internal fun matcherOf(line: String): TextMatcher? {
    if (line.length < 3 || !line.startsWith('/') || !line.endsWith('/')) return TextMatcher { it.contains(line, ignoreCase = true) }
    val regex = try {
        Regex(line.substring(1, line.length - 1), RegexOption.IGNORE_CASE)
    } catch (_: IllegalArgumentException) {
        return null
    }
    return TextMatcher { regex.containsMatchIn(it) }
}

private class CompiledSnapshot(val source: List<String>, val matchers: List<TextMatcher>)

/**
 * Compiles [LinesSetting] entries on demand and caches them by [LinesSetting.value] list identity.
 * [Config] replaces the list on a change, so identity tells whether to recompile.
 */
internal class CompiledMatchers(private val setting: LinesSetting) {
    @Volatile private var compiled = CompiledSnapshot(emptyList(), emptyList())

    fun matchers(): List<TextMatcher> {
        val lines = setting.value
        val last = compiled
        if (last.source === lines) return last.matchers
        return CompiledSnapshot(lines, lines.mapNotNull(::matcherOf)).also { compiled = it }.matchers
    }
}
