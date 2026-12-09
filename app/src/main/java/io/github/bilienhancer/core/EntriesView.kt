package io.github.bilienhancer.core

/**
 * What a list editor shows of [entries], kept oldest first, for the text typed in its field and whether the person
 * expanded the list. With nothing typed, the [COLLAPSED_ENTRIES] newest show unless expanded. With something typed,
 * every entry that contains it, case-insensitively, shows, newest first.
 */
class EntriesView(entries: List<String>, typed: String, expanded: Boolean) {
    /** The typed text, trimmed. Empty when the field is blank. */
    val query: String = typed.trim()

    val total: Int = entries.size

    val filtering: Boolean get() = query.isNotEmpty()

    val shown: List<String> = entries.asReversed().let { newestFirst ->
        when {
            filtering -> newestFirst.filter { it.contains(query, ignoreCase = true) }
            expanded -> newestFirst
            else -> newestFirst.take(COLLAPSED_ENTRIES)
        }
    }

    /** Whether the expand/collapse toggle shows: there are more entries than fit collapsed, and no filter hides it. */
    val toggles: Boolean = !filtering && total > COLLAPSED_ENTRIES

    /** Whether the typed entry is already in the list in any case, so adding it does nothing. */
    val exists: Boolean = filtering && LinesSetting.contains(entries, query)

    /** Where [query] starts in [entry], for highlighting, or -1. */
    fun matchStart(entry: String): Int = if (filtering) entry.indexOf(query, ignoreCase = true) else -1

    companion object {
        const val COLLAPSED_ENTRIES = 12
    }
}
