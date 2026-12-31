package io.github.bilienhancer.core

import org.json.JSONObject

/** The installable file of a [Release]. [sha256] is null for one GitHub gives no digest for. */
data class Apk(val url: String, val size: Long, val sha256: String?)

/** A run of text inside a [NoteBlock], optionally bold or linked to an http(s) [url]. */
data class NoteSpan(val text: String, val bold: Boolean = false, val url: String? = null)

/** A structural block in [Release.notes]. */
sealed interface NoteBlock {
    data class Heading(val text: String) : NoteBlock
    data class Paragraph(val spans: List<NoteSpan>) : NoteBlock

    /** A list entry. [ordinal] is its number for an ordered list or null for a bullet. */
    data class Item(
        val title: String?,
        val body: List<NoteSpan>,
        val ordinal: Int? = null,
        val level: Int = 0,
    ) : NoteBlock
}

/** A published version of the module, with the address of its [page]. */
data class Release(val version: String, val notes: List<NoteBlock>, val page: String, val apk: Apk?) {
    /** In the order of semantic versions: 1.9.0, 1.10.0-beta.2, 1.10.0-beta.10, 1.10.0. */
    fun isNewerThan(installed: String): Boolean {
        val mine = numbers(version)
        val theirs = numbers(installed)
        for (i in 0 until maxOf(mine.size, theirs.size)) {
            val order = mine.getOrElse(i) { 0 }.compareTo(theirs.getOrElse(i) { 0 })
            if (order != 0) return order > 0
        }
        val mineBefore = preRelease(version)
        val theirsBefore = preRelease(installed)
        if (mineBefore.isEmpty() || theirsBefore.isEmpty()) return mineBefore.isEmpty() && theirsBefore.isNotEmpty()
        for ((a, b) in mineBefore zip theirsBefore) {
            val order = compareValues(a.toIntOrNull() ?: Int.MAX_VALUE, b.toIntOrNull() ?: Int.MAX_VALUE).takeIf { it != 0 } ?: a.compareTo(b)
            if (order != 0) return order > 0
        }
        return mineBefore.size > theirsBefore.size
    }

    companion object {
        private val HEADING = Regex("""^[ ]{0,3}#{1,6}[ \t]+(.+?)[ \t]*$""")
        private val UNORDERED = Regex("""^([ \t]*)[-*+][ \t]+(.+)$""")
        private val ORDERED = Regex("""^([ \t]*)(\d+)\.[ \t]+(.+)$""")
        private val ITEM_TITLE = Regex("""^\*\*((?:(?!\*\*).)+)\*\*[ \t]*[\u3000：][ \t]*(.+)$""")

        /** Reads GitHub's answer for one release. */
        fun parse(json: String): Release {
            val release = JSONObject(json)
            val assets = release.getJSONArray("assets")
            val apk = (0 until assets.length()).map(assets::getJSONObject).firstOrNull { it.getString("name").endsWith(".apk") }
            return Release(
                version = release.getString("tag_name").removePrefix("v"),
                notes = if (release.isNull("body")) emptyList() else parseNotes(release.getString("body")),
                page = release.getString("html_url"),
                apk = apk?.let { Apk(it.getString("browser_download_url"), it.getLong("size"), sha256(it.optString("digest"))) },
            )
        }

        /** Turns the Markdown of release notes into structured blocks without dropping unrecognised text. */
        fun parseNotes(markdown: String): List<NoteBlock> {
            val normalized = markdown.replace("\r\n", "\n").replace("\r", "\n")
            val blocks = mutableListOf<NoteBlock>()
            val paragraph = mutableListOf<String>()

            fun flushParagraph() {
                if (paragraph.isEmpty()) return
                val spans = parseInline(paragraph.joinToString("\n"))
                if (spans.isNotEmpty()) blocks += NoteBlock.Paragraph(spans)
                paragraph.clear()
            }

            for (rawLine in normalized.split('\n')) {
                if (rawLine.isBlank()) {
                    flushParagraph()
                    continue
                }
                val heading = HEADING.matchEntire(rawLine)
                if (heading != null) {
                    flushParagraph()
                    blocks += NoteBlock.Heading(heading.groupValues[1].trim())
                    continue
                }
                val unordered = UNORDERED.matchEntire(rawLine)
                if (unordered != null) {
                    flushParagraph()
                    blocks += parseItem(unordered.groupValues[2].trimEnd(), ordinal = null, level = indentLevel(unordered.groupValues[1]))
                    continue
                }
                val ordered = ORDERED.matchEntire(rawLine)
                val ordinal = ordered?.groupValues?.get(2)?.toIntOrNull()
                if (ordered != null && ordinal != null) {
                    flushParagraph()
                    blocks += parseItem(ordered.groupValues[3].trimEnd(), ordinal = ordinal, level = indentLevel(ordered.groupValues[1]))
                    continue
                }
                paragraph += rawLine.trimEnd()
            }
            flushParagraph()
            return blocks
        }

        private fun indentLevel(indent: String): Int = indent.sumOf { if (it == '\t') 2 else 1 } / 2

        private fun parseItem(raw: String, ordinal: Int?, level: Int): NoteBlock.Item {
            val match = ITEM_TITLE.matchEntire(raw)
            if (match != null) {
                val title = match.groupValues[1].trim()
                val body = parseInline(match.groupValues[2])
                if (title.isNotEmpty() && body.isNotEmpty()) {
                    return NoteBlock.Item(title = title, body = body, ordinal = ordinal, level = level)
                }
            }
            return NoteBlock.Item(title = null, body = parseInline(raw), ordinal = ordinal, level = level)
        }

        private fun parseInline(text: String): List<NoteSpan> {
            val spans = mutableListOf<NoteSpan>()
            fun append(chunk: String, bold: Boolean, url: String?) {
                if (chunk.isEmpty()) return
                val last = spans.lastOrNull()
                if (last != null && last.bold == bold && last.url == url) {
                    spans[spans.lastIndex] = last.copy(text = last.text + chunk)
                } else {
                    spans += NoteSpan(chunk, bold, url)
                }
            }

            fun scan(source: String, bold: Boolean, url: String?) {
                val plain = StringBuilder()
                fun flush() {
                    if (plain.isEmpty()) return
                    append(plain.toString(), bold, url)
                    plain.setLength(0)
                }

                var i = 0
                while (i < source.length) {
                    val ch = source[i]
                    if (ch == '`') {
                        val end = source.indexOf('`', i + 1)
                        if (end > i + 1) {
                            flush()
                            append(source.substring(i + 1, end), bold, url)
                            i = end + 1
                            continue
                        }
                    } else if (!bold && ch == '*' && i + 1 < source.length && source[i + 1] == '*') {
                        val end = source.indexOf("**", i + 2)
                        if (end > i + 2) {
                            flush()
                            scan(source.substring(i + 2, end), bold = true, url = url)
                            i = end + 2
                            continue
                        }
                    } else if (url == null && ch == '[') {
                        val closeBracket = source.indexOf(']', i + 1)
                        if (closeBracket > i + 1 && closeBracket + 1 < source.length && source[closeBracket + 1] == '(') {
                            val label = source.substring(i + 1, closeBracket)
                            if ('[' !in label && '\n' !in label) {
                                val closeParen = findClosingParen(source, closeBracket + 2)
                                if (closeParen > closeBracket + 2) {
                                    val target = source.substring(closeBracket + 2, closeParen).trim()
                                    flush()
                                    scan(label, bold = bold, url = safeHttpUrl(target))
                                    i = closeParen + 1
                                    continue
                                }
                            }
                        }
                    }
                    plain.append(ch)
                    i++
                }
                flush()
            }

            scan(text, bold = false, url = null)
            return spans
        }

        private fun findClosingParen(source: String, start: Int): Int {
            var depth = 0
            for (i in start until source.length) {
                when (source[i]) {
                    '(' -> depth++
                    ')' -> if (depth == 0) return i else depth--
                    '\n' -> return -1
                }
            }
            return -1
        }

        private fun safeHttpUrl(target: String): String? {
            if (target.any(Char::isWhitespace)) return null
            val lower = target.lowercase()
            val rest = when {
                lower.startsWith("https://") -> target.substring(8)
                lower.startsWith("http://") -> target.substring(7)
                else -> return null
            }
            return target.takeIf { rest.isNotEmpty() && !rest.startsWith("/") }
        }

        private fun sha256(digest: String) = digest.removePrefix("sha256:").takeIf { it != digest }

        private fun numbers(version: String) = version.substringBefore('+').substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

        private fun preRelease(version: String) = version.substringBefore('+').substringAfter('-', "").split('.').filter(String::isNotEmpty)
    }
}
