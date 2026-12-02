package io.github.bilipure.core

import java.util.concurrent.CopyOnWriteArrayList

fun interface FlagSource {
    fun getBoolean(key: String, default: Boolean): Boolean
}

/**
 * Enabled feature keys, kept as one volatile snapshot so hot paths do a volatile read and a hash lookup,
 * never a prefs lookup. Key is [Feature.key], value is a boolean, default is [Feature.defaultOn].
 */
class Config(private val features: List<Feature>) {
    @Volatile private var enabled: Set<String> = features.filter { it.defaultOn }.mapTo(HashSet()) { it.key }

    /** Where the current values came from, for diagnostics. */
    @Volatile var source: String = "defaults"
        private set

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun isEnabled(key: String): Boolean = key in enabled

    fun subscribe(listener: () -> Unit) {
        listeners.add(listener)
    }

    /** Recomputes the snapshot from [flags]. Returns whether any key changed. */
    @Synchronized
    fun reload(flags: FlagSource, origin: String = "remote"): Boolean {
        val next = features.filter { flags.getBoolean(it.key, it.defaultOn) }.mapTo(HashSet()) { it.key }
        source = origin
        if (next == enabled) return false
        enabled = next
        listeners.forEach { it() }
        return true
    }

    /** No channel to read from. Keeps the defaults and records why. */
    @Synchronized
    fun useDefaults(reason: String) {
        source = "defaults ($reason)"
    }
}
