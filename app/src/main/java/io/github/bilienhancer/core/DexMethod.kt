package io.github.bilienhancer.core

/** Types are spelled as [Class.getName] does: `int`, `void`, `java.lang.String`, `[B`, `[Ljava.lang.String;`. */
data class DexMethod(val className: String, val name: String, val params: List<String>, val returnType: String) {
    val descriptor: String
        get() = "L${className.replace('.', '/')};->$name(${params.joinToString("") { encode(it) }})${encode(returnType)}"

    companion object {
        private val PRIMITIVES = mapOf(
            'Z' to "boolean", 'B' to "byte", 'C' to "char", 'S' to "short",
            'I' to "int", 'J' to "long", 'F' to "float", 'D' to "double",
        )
        private const val VOID = "void"
        private val CODES: Map<String, Char> = PRIMITIVES.entries.associate { (code, name) -> name to code } + (VOID to 'V')

        fun parse(descriptor: String): DexMethod? {
            val arrow = descriptor.indexOf(";->")
            val open = descriptor.indexOf('(')
            val close = descriptor.indexOf(')')
            if (!descriptor.startsWith("L") || arrow < 2 || open < arrow + 4 || close < open) return null
            val className = className(descriptor.substring(1, arrow)) ?: return null
            val name = descriptor.substring(arrow + 3, open)
            if (name.isEmpty()) return null
            val params = ArrayList<String>()
            var at = open + 1
            while (at < close) {
                val (type, next) = type(descriptor, at, close) ?: return null
                params.add(type)
                at = next
            }
            val (returnType, end) = if (descriptor.startsWith("V", close + 1)) VOID to close + 2 else type(descriptor, close + 1, descriptor.length) ?: return null
            return if (end == descriptor.length) DexMethod(className, name, params, returnType) else null
        }

        private fun className(internal: String): String? =
            if (internal.isEmpty() || internal.any { it == '[' || it == '.' || it == ';' }) null else internal.replace('/', '.')

        private fun type(s: String, from: Int, limit: Int): Pair<String, Int>? {
            var at = from
            while (at < limit && s[at] == '[') at++
            if (at >= limit) return null
            val dimensions = at - from
            val c = s[at]
            if (c == 'L') {
                val end = s.indexOf(';', at)
                if (end < 0 || end >= limit) return null
                val owner = className(s.substring(at + 1, end)) ?: return null
                if (dimensions == 0) return if (owner in CODES) null else owner to end + 1
                return "[".repeat(dimensions) + "L$owner;" to end + 1
            }
            val primitive = PRIMITIVES[c] ?: return null
            return if (dimensions == 0) primitive to at + 1 else "[".repeat(dimensions) + c to at + 1
        }

        private fun encode(type: String): String =
            CODES[type]?.toString() ?: if (type.startsWith('[')) type.replace('.', '/') else "L${type.replace('.', '/')};"
    }
}
