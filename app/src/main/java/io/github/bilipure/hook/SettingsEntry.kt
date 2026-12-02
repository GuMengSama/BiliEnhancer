package io.github.bilipure.hook

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import io.github.bilipure.core.Contract
import io.github.bilipure.core.Injection
import io.github.bilipure.core.Logger
import io.github.bilipure.core.MethodRef
import io.github.bilipure.core.PreferenceInjector
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable

/**
 * Adds a "BiliPure" row after the "About" row of Bilibili's settings page, phone and tablet layouts. The row opens
 * the module app's settings.
 */
class SettingsEntry(private val xposed: XposedInterface, private val log: Logger) {
    @Volatile private var host: HostPreferences? = null

    /**
     * For each of the two layouts, one point that adds the row and one that opens the settings when it is clicked.
     * Without the click point the row still works through the plain intent set on it, minus the toast on failure.
     */
    val points: List<HookPoint> = FRAGMENTS.flatMap { fragment ->
        listOf(
            CreatePoint(MethodRef(fragment, "onCreatePreferences", listOf("android.os.Bundle", "java.lang.String"))),
            ClickPoint(MethodRef(fragment, "onPreferenceTreeClick", listOf("androidx.preference.Preference"))),
        )
    }

    /** Created on first use and shared by every point. Throws [HookMissing] when the host has no `androidx.preference`. */
    @Synchronized
    private fun preferences(classLoader: ClassLoader): HostPreferences = host ?: HostPreferences(classLoader).also { host = it }

    private abstract inner class FragmentPoint(private val target: MethodRef) : HookPoint(target.id, xposed, log) {
        final override fun locate(classLoader: ClassLoader): Executable {
            preferences(classLoader)
            return classLoader.resolve(target)
        }
    }

    private inner class CreatePoint(target: MethodRef) : FragmentPoint(target) {
        override fun intercept(chain: XposedInterface.Chain): Any? {
            val result = chain.proceed()
            val fragment = chain.thisObject!!
            try {
                if (addEntry(fragment) == Injection.NO_ANCHOR) {
                    warnOnce("no About row on ${fragment.javaClass.name}", IllegalStateException("anchor missing"))
                }
            } catch (t: Throwable) {
                warnOnce("could not add the entry", t)
            }
            return result
        }
    }

    private inner class ClickPoint(target: MethodRef) : FragmentPoint(target) {
        override fun intercept(chain: XposedInterface.Chain): Any? {
            val clicked = chain.getArg(0)
            val prefs = host
            if (clicked == null || prefs == null || prefs.keyOf(clicked) != KEY) return chain.proceed()
            open(chain.thisObject!!, clicked, prefs)
            return true
        }
    }

    /** Null when the fragment has no screen. */
    private fun addEntry(fragment: Any): Injection? {
        val prefs = checkNotNull(host)
        val screen = fragment.javaClass.getMethod("getPreferenceScreen").invoke(fragment) ?: return null
        return PreferenceInjector.insertAfter(prefs, screen, ABOUT_FRAGMENTS, KEY) { anchor ->
            // Only used when the click point is not installed, from a context that may not be an activity.
            prefs.create(anchor, KEY, TITLE, intent().also { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        }
    }

    private fun open(fragment: Any, clicked: Any, prefs: HostPreferences) {
        val activity = try {
            fragment.javaClass.getMethod("getActivity").invoke(fragment) as? Activity
        } catch (_: Throwable) {
            null
        }
        val context: Context = activity ?: prefs.contextOf(clicked)
        try {
            val intent = intent()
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

    private fun intent(): Intent = Intent().also { it.setClassName(Contract.MODULE_PACKAGE, Contract.SETTINGS_ACTIVITY) }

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
