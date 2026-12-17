package io.github.bilienhancer.core

import java.io.File
import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpacingTest {
    private val mainRoot = File("src/main/java/io/github/bilienhancer").also {
        assertTrue("run from the module directory: ${it.absolutePath}", it.isDirectory)
    }

    @Test
    fun everyTokenSitsOnTheFourDpGrid() {
        val tokens = Spacing::class.java.declaredFields
            .filter { Modifier.isStatic(it.modifiers) && it.type == Int::class.javaPrimitiveType && !it.isSynthetic && '$' !in it.name }
            .associate { it.name to it.getInt(null) }
        assertTrue("no tokens found", tokens.isNotEmpty())
        assertEquals(emptyMap<String, Int>(), tokens.filterValues { it <= 0 || it % 4 != 0 })
    }

    @Test
    fun innerGapsStaySmallerThanTheInsetsAroundThem() {
        val nesting = listOf(Spacing.TIGHT, Spacing.RELATED, Spacing.PART, Spacing.INSET, Spacing.SURFACE)
        assertEquals(nesting.sorted().distinct(), nesting)
        assertTrue(Spacing.INSET < Spacing.SECTION)
        assertTrue(Spacing.GUTTER < Spacing.INSET)
    }

    @Test
    fun spacingCallSitesUseTokensNotLiterals() {
        val offenders = mainRoot.walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java") && it.name != "Spacing.kt" }
            .flatMap { file -> literalSpacings(file.readText()).map { "${file.relativeTo(mainRoot)}: $it" } }
            .toList()
        assertEquals(emptyList<String>(), offenders)
    }

    @Test
    fun theScannerCatchesLiteralsInEveryForm() {
        val source = """
            Modifier.padding(start = 12.dp, top = Spacing.TIGHT.dp)
            Arrangement.spacedBy(8.dp)
            PaddingValues(bottom = x + 24.dp)
            setPadding(dp(activity, 20), 0, 0, 0)
            setPadding(dpi(6), 0, 0, 0)
            topMargin = dp(6)
            Modifier.padding(6f.dp)
            Modifier.padding (6.dp)
            topMargin = x + dp(6)
            setPadding(dp(view.context, 6), 0, 0, 0)
            Modifier.padding(start = Spacing.PART.dp /* ) */, end = 8.dp)
        """.trimIndent()
        assertEquals(11, literalSpacings(source).size)
    }

    @Test
    fun theScannerIgnoresTokensZeroAndNonCode() {
        val source = "Modifier.padding(Spacing.INSET.dp).size(16.dp)\n" +
            "setPadding(dp(Spacing.SURFACE), 0, dp(activity, Spacing.PART), 0)\n" +
            "Modifier.padding(0.dp)\n" +
            "// Modifier.padding(12.dp)\n" +
            "/* setPadding(dp(4), 0, 0, 0) */\n" +
            "Text(\"padding(4.dp)\")\n" +
            "Text(\"\"\"\nspacedBy(8.dp)\n\"\"\")\n" +
            "val c = '('\n" +
            "Modifier.padding(Spacing.GUTTER.dp)\n"
        assertEquals(emptyList<String>(), literalSpacings(source))
    }

    private fun literalSpacings(source: String): List<String> {
        val text = code(source)
        val inCalls = SPACING_CALL.findAll(text).mapNotNull { match ->
            val args = argumentsFrom(text, match.range.last + 1)
            args.takeIf { LITERAL_DP.containsMatchIn(it) || LITERAL_DP_CALL.containsMatchIn(it) }?.let { "${match.value}$it)" }
        }
        val margins = LITERAL_MARGIN.findAll(text).map { it.value }
        return (inCalls + margins).map { it.replace(Regex("\\s+"), " ") }.toList()
    }

    /** [source] with every comment, string and char literal blanked, so only code is scanned. */
    private fun code(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        fun skipTo(end: String, from: Int): Int = source.indexOf(end, from).let { if (it < 0) source.length else it + end.length }
        while (i < source.length) {
            val next = when {
                source.startsWith("//", i) -> source.indexOf('\n', i).let { if (it < 0) source.length else it }
                source.startsWith("/*", i) -> skipTo("*/", i + 2)
                source.startsWith("\"\"\"", i) -> skipTo("\"\"\"", i + 3)
                source[i] == '"' || source[i] == '\'' -> {
                    var j = i + 1
                    while (j < source.length && source[j] != source[i] && source[j] != '\n') j += if (source[j] == '\\') 2 else 1
                    minOf(j + 1, source.length)
                }
                else -> {
                    out.append(source[i])
                    i++
                    continue
                }
            }
            out.append(' ')
            i = next
        }
        return out.toString()
    }

    /** The text between the parenthesis that opens at [start] - 1 and its matching close. */
    private fun argumentsFrom(text: String, start: Int): String {
        var depth = 1
        var i = start
        while (i < text.length && depth > 0) {
            when (text[i]) {
                '(' -> depth++
                ')' -> depth--
            }
            i++
        }
        return text.substring(start, i - 1)
    }

    private companion object {
        val SPACING_CALL = Regex("""\b(padding|spacedBy|PaddingValues|setPadding|setPaddingRelative|setMargins)\s*\(""")
        val LITERAL_DP = Regex("""(?<![\w.])(?!0(\.0+)?f?\.dp)\d+(\.\d+)?f?\.dp\b""")
        val LITERAL_DP_CALL = Regex("""\bdpi?\(\s*([\w.]+\s*,\s*)?\d""")
        val LITERAL_MARGIN = Regex("""\b(topMargin|bottomMargin|leftMargin|rightMargin|marginStart|marginEnd)\s*=[^\n;]*?\bdpi?\(\s*([\w.]+\s*,\s*)?\d""")
    }
}
