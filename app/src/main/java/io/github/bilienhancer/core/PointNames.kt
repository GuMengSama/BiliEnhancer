package io.github.bilienhancer.core

object PointNames {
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
