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
 * defaults stay and the reason goes into the diagnostics.
 */
class RemoteConfig(private val xposed: XposedInterface, private val config: Config, private val log: Logger) {
    // Remote preferences hold their listeners weakly.
    private var prefs: SharedPreferences? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> reload() }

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
