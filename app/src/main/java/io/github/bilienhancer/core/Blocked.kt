package io.github.bilienhancer.core

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** What a feature's count stands for on the status page. */
enum class Tally {
    /** Cards, comments or other entries taken out of a list. */
    ITEMS,

    /** Popups, requests or checks stopped before they happened. */
    BLOCKS,

    /** Ads or segments the user did not have to sit through. */
    SKIPS,
}

/**
 * How a rule says what it kept from the user. [Router] opens a tally around each rule it runs, on that thread, and keeps
 * the count only when the rule's result reaches the host. Outside a rule run [add] does nothing.
 */
object Blocked {
    private val open = ThreadLocal<LongArray?>()

    fun add(count: Int) {
        if (count > 0) open.get()?.let { it[0] += count }
    }

    /** Runs [block] with a fresh tally and returns its result with what it counted. */
    internal fun <T> tally(block: () -> T): Pair<T, Long> {
        val outer = open.get()
        val cell = LongArray(1)
        open.set(cell)
        try {
            return block() to cell[0]
        } finally {
            open.set(outer)
        }
    }
}

/** Counts per feature key: what this process counted plus what [restore] brought back from the ones before it. */
class BlockCounts {
    private val counts = ConcurrentHashMap<String, AtomicLong>()

    /** Called after each [add] that changed a count, on the adding thread. */
    @Volatile var onAdd: () -> Unit = {}

    fun add(key: String, count: Long) {
        if (count <= 0) return
        counts.computeIfAbsent(key) { AtomicLong() }.addAndGet(count)
        onAdd()
    }

    /** Adds [saved] once, so counts taken before it was read still add up. */
    fun restore(saved: Map<String, Long>) {
        for ((key, count) in saved) if (count > 0) counts.computeIfAbsent(key) { AtomicLong() }.addAndGet(count)
    }

    operator fun get(key: String): Long = counts[key]?.get() ?: 0

    fun snapshot(): Map<String, Long> = counts.mapValues { it.value.get() }.filterValues { it > 0 }

    companion object {
        /** One `key<TAB>count` line per feature. [decode] treats its input as untrusted and skips what it cannot read. */
        fun encode(counts: Map<String, Long>): String = counts.entries.joinToString("\n") { (key, count) -> Fields.line(key, count.toString()) }

        fun decode(text: String): Map<String, Long> = buildMap {
            for (line in text.lineSequence()) {
                val parts = Fields.split(line, MAX_KEY_LENGTH)
                if (parts.size != 2) continue
                val count = parts[1].toLongOrNull()?.takeIf { it > 0 } ?: continue
                put(parts[0], count)
            }
        }

        private const val MAX_KEY_LENGTH = 128
    }
}
