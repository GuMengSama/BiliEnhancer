package io.github.bilienhancer.app

/**
 * A least-recently-used cache sized in bytes, where a result may be stored only if its key was not invalidated since the
 * caller read [generation]. A load that decodes a file while a newer file replaces it reads the generation first, so the
 * stale result is refused instead of cached over the fresh one.
 */
internal class IconCache<V : Any>(private val maxBytes: Int, private val sizeOf: (V) -> Int) {
    private val entries = LinkedHashMap<String, V>(16, 0.75f, true)
    private val generations = HashMap<String, Int>()
    private var bytes = 0

    @Synchronized
    fun get(key: String): V? = entries[key]

    @Synchronized
    fun generation(key: String): Int = generations[key] ?: 0

    /** Stores [value] and returns true when [key] is still at [generation]. A value larger than the whole budget is not kept. */
    @Synchronized
    fun putIfCurrent(key: String, generation: Int, value: V): Boolean {
        if (generation(key) != generation) return false
        entries.put(key, value)?.let { bytes -= sizeOf(it) }
        bytes += sizeOf(value)
        val eldest = entries.entries.iterator()
        while (bytes > maxBytes && eldest.hasNext()) {
            bytes -= sizeOf(eldest.next().value)
            eldest.remove()
        }
        return true
    }

    /** Drops [key] and refuses any result decoded before this call. */
    @Synchronized
    fun invalidate(key: String) {
        generations[key] = generation(key) + 1
        entries.remove(key)?.let { bytes -= sizeOf(it) }
    }
}
