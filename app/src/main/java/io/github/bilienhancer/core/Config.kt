package io.github.bilienhancer.core

import java.util.concurrent.CopyOnWriteArrayList

fun interface FlagSource {
    fun getBoolean(key: String, default: Boolean): Boolean

    fun getInt(key: String, default: Int): Int = default

    fun getString(key: String, default: String?): String? = default
}

/**
 * Enabled feature keys, kept as one volatile snapshot so hot paths do a volatile read and a hash lookup,
 * never a prefs lookup. Key is [Feature.key], value is a boolean, default is [Feature.defaultOn]. A [Feature.alwaysOn] feature is in the set whatever is stored.
 * Each feature's [Setting] is read the same way into its `value`, key [Setting.key]: an [IntSetting] falls back to
 * [IntSetting.default], a [LinesSetting] keeps the lines [LinesSetting.parse] finds in the stored text, a
 * [MultiChoiceSetting] keeps the option keys [MultiChoiceSetting.parse] finds in the stored text, a [ModesSetting] keeps
 * the modes [ModesSetting.parse] finds in it, a [TextSetting] keeps what [TextSetting.accept] gives for it or nothing, and a
 * [VisualSetting] keeps the stored text. The [Appearance] settings are read with them.
 */
class Config(private val features: List<Feature>) {
    private val settings = features.flatMap { it.allSettings } + Appearance.all

    @Volatile private var enabled: Set<String> = features.filter { it.alwaysOn || it.defaultOn }.mapTo(HashSet()) { it.key }

    /** Where the current values came from, for diagnostics. */
    @Volatile var source: String = "defaults"
        private set

    /** The [restartStamps] of the first values read, which Bilibili started with. Null while none were, as without a channel. */
    @Volatile var startedWith: Map<String, String>? = null
        private set

    /** The [Contract.KEY_CONFIG_REVISION] of the values last read, null when their writer left none. */
    @Volatile var revision: String? = null
        private set

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun isEnabled(key: String): Boolean = key in enabled

    /** [text], an error message, without what the person typed into the settings or what else identifies them. */
    fun redact(text: String): String = Redact.message(text, settings.flatMap { it.secrets() })

    /** Like [redact] at any length, for a log line. */
    fun redactLine(text: String): String = Redact.text(text, settings.flatMap { it.secrets() })

    fun subscribe(listener: () -> Unit) {
        listeners.add(listener)
    }

    /**
     * Recomputes the snapshot and the setting values from [flags]. A stored [IntSetting] outside its range counts as unset.
     * Returns whether the enabled set or any setting value changed.
     */
    @Synchronized
    fun reload(flags: FlagSource, origin: String = "remote"): Boolean {
        val next = features.filter { it.alwaysOn || flags.getBoolean(it.key, it.defaultOn) }.mapTo(HashSet()) { it.key }
        val reads = settings.map { read(it, flags) }
        source = origin
        revision = Ids.parse(flags.getString(Contract.KEY_CONFIG_REVISION, null))
        if (startedWith == null) startedWith = restartStamps(features, flags)
        if (next == enabled && reads.none { it.changed }) return false
        reads.forEach { it.apply() }
        enabled = next
        listeners.forEach { it() }
        return true
    }

    private class Read(val changed: Boolean, val apply: () -> Unit)

    private fun read(setting: Setting, flags: FlagSource): Read =
        when (setting) {
            is IntSetting -> {
                val value = setting.accept(flags.getInt(setting.key, setting.default))
                Read(setting.value != value) { setting.value = value }
            }
            is LinesSetting -> {
                val value = LinesSetting.parse(flags.getString(setting.key, null))
                Read(setting.value != value) { setting.value = value }
            }
            is MultiChoiceSetting -> {
                val value = setting.parse(flags.getString(setting.key, null))
                Read(setting.value != value) { setting.value = value }
            }
            is ModesSetting -> {
                val value = setting.parse(flags.getString(setting.key, null))
                Read(setting.value != value) { setting.value = value }
            }
            is TextSetting -> {
                val value = setting.accept(flags.getString(setting.key, null).orEmpty()).orEmpty()
                Read(setting.value != value) { setting.value = value }
            }
            is BoolSetting -> {
                val value = flags.getBoolean(setting.key, setting.default)
                Read(setting.value != value) { setting.value = value }
            }
            is VisualSetting -> {
                val value = flags.getString(setting.key, "").orEmpty()
                Read(setting.value != value) { setting.value = value }
            }
            is AccountSetting -> {
                val value = flags.getString(setting.key, "").orEmpty().trim()
                Read(setting.value != value) { setting.value = value }
            }
        }

    /** No channel to read from. Keeps the defaults and records why. */
    @Synchronized
    fun useDefaults(reason: String) {
        source = "defaults ($reason)"
    }
}
