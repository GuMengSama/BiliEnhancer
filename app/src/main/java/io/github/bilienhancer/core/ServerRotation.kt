package io.github.bilienhancer.core

/**
 * Picks the lookup order across [servers], combining sticky preference for a responsive server with per-server
 * exponential backoff so dead servers are skipped until their cooldown expires and then half-open probed.
 */
class ServerRotation(
    private val servers: List<String>,
    private val backoffMs: LongArray = DEFAULT_BACKOFF_MS,
) {
    init {
        require(servers.isNotEmpty() && servers.distinct().size == servers.size) { "servers $servers" }
        require(backoffMs.isNotEmpty() && backoffMs.all { it > 0L }) { "backoffMs" }
    }

    private class Backoff(var level: Int = 0, var openUntil: Long = 0L)

    private val indices = servers.withIndex().associate { it.value to it.index }
    private var preferred = 0
    private val tripped = HashMap<String, Backoff>()

    /**
     * All servers in lookup order at [nowMs]: healthy ones first (starting at the preferred server and wrapping
     * around), followed by circuit-open ones ordered by earliest expiry so a total outage still retries cleanly.
     */
    @Synchronized
    fun order(nowMs: Long = System.currentTimeMillis()): List<String> {
        val rotated = servers.subList(preferred, servers.size) + servers.subList(0, preferred)
        val (available, open) = rotated.partition { (tripped[it]?.openUntil ?: Long.MIN_VALUE) <= nowMs }
        return if (open.isEmpty()) available else available + open.sortedBy { tripped.getValue(it).openUntil }
    }

    /**
     * Marks [server] healthy and clears its backoff. When [prefer] is true (a reply with segment data), makes
     * [server] the preferred one; passing false keeps the current preference so an empty reply from a mirror does
     * not permanently displace the primary while failed servers remain deprioritized by backoff.
     */
    @Synchronized
    fun worked(server: String, prefer: Boolean = true) {
        val at = indices[server] ?: return
        tripped.remove(server)
        if (prefer) preferred = at
    }

    /** Opens [server]'s circuit at [nowMs] using the next step in [backoffMs]. */
    @Synchronized
    fun failed(server: String, nowMs: Long = System.currentTimeMillis()) {
        if (server !in indices) return
        val state = tripped.getOrPut(server) { Backoff() }
        val delay = backoffMs[state.level.coerceAtMost(backoffMs.lastIndex)]
        state.openUntil = nowMs + delay
        state.level = (state.level + 1).coerceAtMost(backoffMs.lastIndex)
    }

    companion object {
        /** 1 min -> 5 min -> 30 min -> 2 hours. */
        val DEFAULT_BACKOFF_MS = longArrayOf(
            60_000L,
            5 * 60_000L,
            30 * 60_000L,
            2 * 60 * 60_000L,
        )
    }
}
