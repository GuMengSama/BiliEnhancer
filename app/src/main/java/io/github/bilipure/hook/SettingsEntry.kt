package io.github.bilipure.hook

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import io.github.bilipure.core.AdapterStatus
import io.github.bilipure.core.Contract
import io.github.bilipure.core.Diagnostics
import io.github.bilipure.core.DiagnosticsCodec
import io.github.bilipure.core.Injection
import io.github.bilipure.core.Logger
import io.github.bilipure.core.PreferenceInjector
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Adds a "BiliPure" row after the "About" row of Bilibili's settings page, phone and tablet layouts. The row opens
 * the module app's settings with a diagnostics snapshot taken at click time.
 */
class SettingsEntry(
    private val xposed: XposedInterface,
    private val log: Logger,
    private val diagnostics: () -> Diagnostics,
) {
    private lateinit var prefs: HostPreferences
    private val warned = AtomicBoolean()

    /** One result per settings fragment, each installed on its own. */
    fun install(classLoader: ClassLoader): List<Pair<String, AdapterStatus>> {
        val installed = try {
            prefs = HostPreferences(classLoader)
            null
        } catch (e: HookMissing) {
            AdapterStatus.Missing(e.what)
        } catch (t: Throwable) {
            log.error("settings entry: host preferences unavailable", t)
            AdapterStatus.Failed("${t.javaClass.simpleName}: ${t.message}")
        }
        return FRAGMENTS.map { name ->
            name to (installed ?: hookFragment(classLoader, name))
        }
    }

    private fun hookFragment(classLoader: ClassLoader, name: String): AdapterStatus = try {
        val fragment = classLoader.load(name)
        val onCreate = fragment.declaredMethod("onCreatePreferences", Bundle::class.java, String::class.java)
        xposed.hook(onCreate).intercept { chain ->
            val result = chain.proceed()
            try {
                addEntry(chain.thisObject!!)
            } catch (t: Throwable) {
                warnOnce("could not add the entry", t)
            }
            result
        }
        hookClick(fragment)
        AdapterStatus.Installed
    } catch (e: HookMissing) {
        AdapterStatus.Missing(e.what)
    } catch (t: Throwable) {
        log.error("settings entry: $name failed to install", t)
        AdapterStatus.Failed("${t.javaClass.simpleName}: ${t.message}")
    }

    /**
     * The click hook is what gives the row a diagnostics snapshot taken at click time. Without it the row still
     * works, through the plain intent set on it, just without diagnostics.
     */
    private fun hookClick(fragment: Class<*>) {
        val onClick: Method = try {
            fragment.declaredMethod("onPreferenceTreeClick", prefs.preferenceClass)
        } catch (e: HookMissing) {
            log.warn("settings entry: ${e.what} missing, the row opens without diagnostics")
            return
        }
        xposed.hook(onClick).intercept { chain ->
            val clicked = chain.getArg(0)
            if (clicked != null && prefs.keyOf(clicked) == KEY) {
                open(chain.thisObject!!, clicked)
                true
            } else {
                chain.proceed()
            }
        }
    }

    private fun addEntry(fragment: Any) {
        val screen = fragment.javaClass.getMethod("getPreferenceScreen").invoke(fragment) ?: return
        val result = PreferenceInjector.insertAfter(prefs, screen, ABOUT_FRAGMENTS, KEY) { anchor ->
            // Only used when the click hook is missing, from a context that may not be an activity.
            prefs.create(anchor, KEY, TITLE, intent(withDiagnostics = false).also { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        }
        if (result == Injection.NO_ANCHOR) warnOnce("no About row on ${fragment.javaClass.name}", IllegalStateException("anchor missing"))
    }

    private fun open(fragment: Any, clicked: Any) {
        val activity = try {
            fragment.javaClass.getMethod("getActivity").invoke(fragment) as? Activity
        } catch (_: Throwable) {
            null
        }
        val context: Context = activity ?: prefs.contextOf(clicked)
        try {
            val intent = intent(withDiagnostics = true)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (t: Throwable) {
            log.warn("settings entry: could not open ${Contract.SETTINGS_ACTIVITY}", t)
            try {
                Toast.makeText(context, FALLBACK_TOAST, Toast.LENGTH_LONG).show()
            } catch (_: Throwable) {
                // Nothing more to do in the host.
            }
        }
    }

    private fun intent(withDiagnostics: Boolean): Intent {
        val intent = Intent()
        intent.setClassName(Contract.MODULE_PACKAGE, Contract.SETTINGS_ACTIVITY)
        if (withDiagnostics) addDiagnostics(intent)
        return intent
    }

    private fun addDiagnostics(intent: Intent) {
        val lines = try {
            ArrayList(DiagnosticsCodec.encode(diagnostics()))
        } catch (t: Throwable) {
            log.warn("settings entry: diagnostics unavailable", t)
            return
        }
        intent.putStringArrayListExtra(Contract.EXTRA_DIAGNOSTICS, lines)
    }

    private fun warnOnce(what: String, error: Throwable) {
        if (warned.compareAndSet(false, true)) log.warn("settings entry: $what", error)
    }

    private companion object {
        const val KEY = "bilipure"
        const val TITLE = "BiliPure"
        const val FALLBACK_TOAST = "无法打开 BiliPure 设置，请从桌面打开 BiliPure"

        val FRAGMENTS = listOf(
            "com.bilibili.app.preferences.BiliPreferencesActivity\$BiliPreferencesFragment",
            "com.bilibili.app.preferences.fragment.WideBiliPreferencesFragment",
        )

        // The tablet layout's About row opens WideHelpFragment (res/2zQ.xml), the phone layout's opens HelpFragment.
        val ABOUT_FRAGMENTS = setOf(
            "com.bilibili.app.preferences.fragment.HelpFragment",
            "com.bilibili.app.preferences.fragment.WideHelpFragment",
        )
    }
}
