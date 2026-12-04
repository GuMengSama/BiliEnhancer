package io.github.bilipure.core

import java.util.concurrent.CopyOnWriteArrayList

fun interface FlagSource {
    fun getBoolean(key: String, default: Boolean): Boolean

    fun getInt(key: String, default: Int): Int = default
}

/**
 * Enabled feature keys, kept as one volatile snapshot so hot paths do a volatile read and a hash lookup,
 * never a prefs lookup. Key is [Feature.key], value is a boolean, default is [Feature.defaultOn].
 * Each feature's [IntSetting] is read the same way into [IntSetting.value], key [IntSetting.key], default [IntSetting.default].
 */
class Config(private val features: List<Feature>) {
    private val settings = features.mapNotNull { it.setting }

    @Volatile private var enabled: Set<String> = features.filter { it.defaultOn }.mapTo(HashSet()) { it.key }

    /** Where the current values came from, for diagnostics. */
    @Volatile var source: String = "defaults"
        private set

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun isEnabled(key: String): Boolean = key in enabled

    fun subscribe(listener: () -> Unit) {
        listeners.add(listener)
    }

    /**
     * Recomputes the snapshot and the setting values from [flags]. A stored setting outside its range counts as unset.
     * Returns whether the enabled set or any setting value changed.
     */
    @Synchronized
    fun reload(flags: FlagSource, origin: String = "remote"): Boolean {
        val next = features.filter { flags.getBoolean(it.key, it.defaultOn) }.mapTo(HashSet()) { it.key }
        val values = settings.map { setting -> flags.getInt(setting.key, setting.default).takeIf { it in setting.values } ?: setting.default }
        source = origin
        val valuesChanged = settings.zip(values).any { (setting, value) -> setting.value != value }
        if (next == enabled && !valuesChanged) return false
        settings.zip(values).forEach { (setting, value) -> setting.value = value }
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
