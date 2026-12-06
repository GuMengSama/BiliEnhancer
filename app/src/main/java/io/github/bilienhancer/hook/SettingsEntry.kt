package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Injection
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.MethodRef
import io.github.bilienhancer.core.PreferenceInjector
import io.github.bilienhancer.core.SettingsPoints
import io.github.bilienhancer.core.isInstalled
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable

/**
 * Adds BiliEnhancer settings entries inside Bilibili: a "BiliEnhancer" row after "About" on the phone and tablet
 * settings pages, and a long-press listener on the home top-left avatar. Each opens [InAppSettings] when live, or
 * [ModuleApp] otherwise.
 */
class SettingsEntry(
    private val xposed: XposedInterface,
    private val log: Logger,
    private val inApp: InAppSettings,
    private val moduleApp: ModuleApp,
    private val viewContext: (View) -> Context? = View::getContext,
    private val findView: (View, Int) -> View? = View::findViewById,
    /** Whether the config is live: only then does the in-app page show true values and save. */
    private val connected: () -> Boolean,
) {
    @Volatile private var host: HostPreferences? = null

    val points: List<HookPoint> = SettingsPoints.FRAGMENTS.flatMap { fragment ->
        listOf(CreatePoint(SettingsPoints.create(fragment)), ClickPoint(SettingsPoints.click(fragment)))
    } + inApp.point + AvatarPoint()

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
            open(activityOf(chain.thisObject!!) ?: prefs.contextOf(clicked))
            return true
        }
    }

    private inner class AvatarPoint : HookPoint(SettingsPoints.MAIN_FRAME_VIEW_CREATED.id, xposed, log) {
        override fun find(classLoader: ClassLoader): Executable = classLoader.resolve(SettingsPoints.MAIN_FRAME_VIEW_CREATED)

        override fun intercept(chain: XposedInterface.Chain): Any? {
            val result = chain.proceed()
            val fragment = chain.thisObject ?: return result
            val root = chain.getArg(0) as? View ?: return result
            try {
                val pkg = viewContext(root)?.packageName?.takeIf { it.isNotEmpty() } ?: Contract.HOST_PACKAGE
                val id = root.resources?.getIdentifier(SettingsPoints.AVATAR_LAYOUT_ID, "id", pkg) ?: 0
                val avatar = if (id != 0) findView(root, id) else null
                if (avatar == null) {
                    warnOnce(
                        "no ${SettingsPoints.AVATAR_LAYOUT_ID} view on ${fragment.javaClass.name}",
                        IllegalStateException("avatar view missing"),
                    )
                    return result
                }
                avatar.setOnLongClickListener { clicked ->
                    try {
                        open(activityOf(fragment) ?: checkNotNull(viewContext(clicked)))
                    } catch (t: Throwable) {
                        warnOnce("could not open settings from avatar", t)
                    }
                    true
                }
            } catch (t: Throwable) {
                warnOnce("could not bind avatar long-press", t)
            }
            return result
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

    private fun activityOf(fragment: Any): Activity? = try {
        fragment.javaClass.getMethod("getActivity").invoke(fragment) as? Activity
    } catch (_: Throwable) {
        null
    }

    private fun open(context: Context) {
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
