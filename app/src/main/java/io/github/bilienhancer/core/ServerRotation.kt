package io.github.bilienhancer.core

/** Which of [servers] to ask first: the one that answered last, so a dead primary costs a timeout only until a mirror answers. */
class ServerRotation(private val servers: List<String>) {
    init {
        require(servers.isNotEmpty() && servers.distinct().size == servers.size) { "servers $servers" }
    }

    @Volatile
    private var preferred = 0

    /** All servers, starting at the preferred one and wrapping around. */
    fun order(): List<String> {
        val first = preferred
        return servers.subList(first, servers.size) + servers.subList(0, first)
    }

    /** Makes [server] the preferred one. A server outside the list changes nothing. */
    @Synchronized
    fun worked(server: String) {
        val at = servers.indexOf(server)
        if (at >= 0) preferred = at
    }
}
