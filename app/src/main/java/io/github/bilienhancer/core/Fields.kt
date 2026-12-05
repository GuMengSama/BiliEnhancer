package io.github.bilienhancer.core

internal object Fields {
    fun line(vararg fields: String) = fields.joinToString("\t") { escape(it) }

    fun split(line: String, maxField: Int): List<String> = line.split('\t').map { unescape(it).take(maxField) }

    private fun escape(s: String): String {
        if (s.none { it == '%' || it == '\t' || it == '\n' || it == '\r' }) return s
        return buildString {
            for (c in s) when (c) {
                '%' -> append("%25")
                '\t' -> append("%09")
                '\n' -> append("%0A")
                '\r' -> append("%0D")
                else -> append(c)
            }
        }
    }

    private val ESCAPES = mapOf("%25" to '%', "%09" to '\t', "%0A" to '\n', "%0D" to '\r')

    private fun unescape(s: String): String {
        if ('%' !in s) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val decoded = if (s[i] == '%' && i + 3 <= s.length) ESCAPES[s.substring(i, i + 3)] else null
            if (decoded != null) {
                out.append(decoded)
                i += 3
            } else {
                out.append(s[i])
                i++
            }
        }
        return out.toString()
    }
}
