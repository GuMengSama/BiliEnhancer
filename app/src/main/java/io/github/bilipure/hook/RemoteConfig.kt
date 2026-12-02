package io.github.bilipure.hook

import android.content.SharedPreferences
import io.github.bilipure.core.Config
import io.github.bilipure.core.Contract
import io.github.bilipure.core.FlagSource
import io.github.bilipure.core.Logger
import io.github.libxposed.api.XposedInterface

/**
 * Feeds [Config] from the framework's read-only remote preferences, group [Contract.PREFS_GROUP], and follows later changes so
 * most switches take effect without restarting the host. Without a channel (NPatch integrated mode) the
 * defaults stay and the reason goes into the diagnostics. [onChange] runs after every change of any preference, with
 * the config already reloaded, on the framework's callback thread.
 */
class RemoteConfig(
    private val xposed: XposedInterface,
    private val config: Config,
    private val log: Logger,
    private val onChange: () -> Unit,
) {
    // Remote preferences hold their listeners weakly.
    private var prefs: SharedPreferences? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        reload()
        try {
            onChange()
        } catch (t: Throwable) {
            log.warn("remote preferences: change handler failed", t)
        }
    }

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

    /** The string at [key], null when it is absent or not a string. */
    fun string(key: String): String? =
        try {
            prefs?.getString(key, null)
        } catch (_: ClassCastException) {
            null
        }

    /** The string set at [key], empty when it is absent or not a string set. */
    fun strings(key: String): Set<String> =
        try {
            prefs?.getStringSet(key, null)?.toSet().orEmpty()
        } catch (_: ClassCastException) {
            emptySet()
        }

    private fun reload() {
        val remote = prefs ?: return
        val changed = config.reload(
            FlagSource { key, default ->
                try {
                    remote.getBoolean(key, default)
                } catch (_: ClassCastException) {
                    default
                }
            },
        )
        if (changed) log.info("config changed")
    }
}
