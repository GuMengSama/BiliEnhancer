package io.github.bilienhancer.hook

import android.content.SharedPreferences
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.FlagSource
import io.github.bilienhancer.core.Logger
import io.github.libxposed.api.XposedInterface

/**
 * Feeds [Config] from the framework's read-only remote preferences, group [Contract.PREFS_GROUP], and follows later changes so
 * most switches take effect without restarting the host. Without a channel (NPatch integrated mode) the
 * defaults stay and the reason goes into the diagnostics.
 */
class RemoteConfig(
    private val xposed: XposedInterface,
    private val config: Config,
    private val log: Logger,
    private val onChange: () -> Unit,
) {
    // Remote preferences hold their listeners weakly.
    @Volatile private var prefs: SharedPreferences? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        reload()
        try {
            onChange()
        } catch (t: Throwable) {
            log.warn("remote preferences: change handler failed", t)
        }
    }

    /** Whether the framework handed over its remote preferences, so a settings page has live values to show. */
    val connected: Boolean get() = prefs != null

    fun start() {
        try {
            val remote = xposed.getRemotePreferences(Contract.PREFS_GROUP)
            prefs = remote
            reload()
            remote.registerOnSharedPreferenceChangeListener(listener)
        } catch (t: Throwable) {
            config.useDefaults("${t.javaClass.simpleName}: ${t.message}")
            log.warn("no remote preferences, using defaults", t)
        }
    }

    fun string(key: String): String? =
        try {
            prefs?.getString(key, null)
        } catch (_: ClassCastException) {
            null
        }

    fun strings(key: String): Set<String> =
        try {
            prefs?.getStringSet(key, null)?.toSet().orEmpty()
        } catch (_: ClassCastException) {
            emptySet()
        }

    private fun reload() {
        val remote = prefs ?: return
        val changed = config.reload(
            object : FlagSource {
                override fun getBoolean(key: String, default: Boolean) =
                    try {
                        remote.getBoolean(key, default)
                    } catch (_: ClassCastException) {
                        default
                    }

                override fun getInt(key: String, default: Int) =
                    try {
                        remote.getInt(key, default)
                    } catch (_: ClassCastException) {
                        default
                    }

                override fun getString(key: String, default: String?) =
                    try {
                        remote.getString(key, default)
                    } catch (_: ClassCastException) {
                        default
                    }
            },
        )
        if (changed) log.info("config changed")
    }
}
