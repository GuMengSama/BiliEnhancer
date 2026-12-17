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
            Modifier.padding(Spacing.INSET.dp).size(16.dp)
            setPadding(dp(Spacing.SURFACE), 0, dp(activity, Spacing.PART), 0)
            Modifier.padding(0.dp)
        """.trimIndent()
        assertEquals(6, literalSpacings(source).size)
    }

    private fun literalSpacings(text: String): List<String> {
        val inCalls = SPACING_CALL.findAll(text).mapNotNull { match ->
            val args = argumentsFrom(text, match.range.last + 1)
            args.takeIf { LITERAL_DP.containsMatchIn(it) || LITERAL_DP_CALL.containsMatchIn(it) }?.let { "${match.value}$it)" }
        }
        val margins = LITERAL_MARGIN.findAll(text).map { it.value }
        return (inCalls + margins).map { it.replace(Regex("\\s+"), " ") }.toList()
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
        val SPACING_CALL = Regex("""\b(padding|spacedBy|PaddingValues|setPadding|setPaddingRelative|setMargins)\(""")
        val LITERAL_DP = Regex("""(?<![\w.])(?!0\.dp)\d+(\.\d+)?\.dp\b""")
        val LITERAL_DP_CALL = Regex("""\bdpi?\(\s*(\w+\s*,\s*)?\d""")
        val LITERAL_MARGIN = Regex("""\b(topMargin|bottomMargin|leftMargin|rightMargin|marginStart|marginEnd)\s*=\s*dpi?\(\s*(\w+\s*,\s*)?\d+\s*\)""")
    }
}
