package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import android.content.Intent
import io.github.bilienhancer.core.Injection
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.MethodRef
import io.github.bilienhancer.core.PreferenceInjector
import io.github.bilienhancer.core.SettingsPoints
import io.github.bilienhancer.core.isInstalled
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable

/**
 * Adds a "BiliEnhancer" row after the "About" row of Bilibili's settings page, phone and tablet layouts. It opens
 * BiliEnhancer's settings inside Bilibili ([InAppSettings]), or the module app when the config is not live.
 */
class SettingsEntry(
    private val xposed: XposedInterface,
    private val log: Logger,
    private val inApp: InAppSettings,
    private val moduleApp: ModuleApp,
    /** Whether the config is live: only then does the in-app page show true values and save. */
    private val connected: () -> Boolean,
) {
    @Volatile private var host: HostPreferences? = null

    val points: List<HookPoint> = SettingsPoints.FRAGMENTS.flatMap { fragment ->
        listOf(CreatePoint(SettingsPoints.create(fragment)), ClickPoint(SettingsPoints.click(fragment)))
    } + inApp.point

    @Synchronized
    private fun preferences(classLoader: ClassLoader): HostPreferences = host ?: HostPreferences(classLoader).also { host = it }

    private abstract inner class FragmentPoint(private val target: MethodRef) : HookPoint(target.id, xposed, log) {
        final override fun find(classLoader: ClassLoader): Executable = classLoader.resolve(target)

        final override fun bind(target: Executable, classLoader: ClassLoader) {
            preferences(classLoader)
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

    private fun addEntry(fragment: Any): Injection? {
        val prefs = checkNotNull(host)
        val screen = fragment.javaClass.getMethod("getPreferenceScreen").invoke(fragment) ?: return null
        return PreferenceInjector.insertAfter(prefs, screen, ABOUT_FRAGMENTS, KEY) { anchor ->
            // Only used when the click point is not installed, from a context that may not be an activity.
            prefs.create(anchor, KEY, TITLE, moduleApp.intent().also { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        }
    }

    private fun open(fragment: Any, clicked: Any, prefs: HostPreferences) {
        val activity = try {
            fragment.javaClass.getMethod("getActivity").invoke(fragment) as? Activity
        } catch (_: Throwable) {
            null
        }
        val context: Context = activity ?: prefs.contextOf(clicked)
        if (connected() && inApp.point.status.isInstalled && inApp.open(context)) return
        moduleApp.open(context)
    }

    private companion object {
        const val KEY = "bilienhancer"
        const val TITLE = "BiliEnhancer"

        // The tablet layout's About row opens WideHelpFragment (res/2zQ.xml), the phone layout's opens HelpFragment.
        val ABOUT_FRAGMENTS = setOf(
            "com.bilibili.app.preferences.fragment.HelpFragment",
            "com.bilibili.app.preferences.fragment.WideHelpFragment",
        )
    }
}
