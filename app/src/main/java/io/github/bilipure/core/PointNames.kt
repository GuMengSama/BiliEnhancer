package io.github.bilipure.core

/** Short names for hook point ids, for people to read. */
object PointNames {
    /**
     * `a.b.C$D.m(x.Y,int)` becomes `C.D.m(Y, int)`: package prefixes go, a nested class keeps its outer class.
     * An id that is not a method id, such as an adapter's, comes back as it is.
     */
    fun short(id: String): String {
        val open = id.indexOf('(')
        if (open < 0 || !id.endsWith(")")) return id
        val owner = id.substring(0, open).substringBeforeLast('.', "")
        if (owner.isEmpty()) return id
        val name = id.substring(owner.length + 1, open)
        val params = id.substring(open + 1, id.length - 1)
        val shortParams = if (params.isEmpty()) "" else params.split(',').joinToString(", ") { simple(it) }
        return "${simple(owner)}.$name($shortParams)"
    }

    private fun simple(type: String) = type.substringAfterLast('.').replace('$', '.')
}
