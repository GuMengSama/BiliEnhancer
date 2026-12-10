package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import android.view.View
import io.github.bilienhancer.core.Appearance
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.MineInjection
import io.github.bilienhancer.core.MineMenu
import io.github.bilienhancer.core.MineMenuInjector
import io.github.bilienhancer.core.SettingsPoints
import io.github.bilienhancer.core.SettingsStyle
import io.github.bilienhancer.core.isInstalled
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Adds BiliEnhancer settings entries inside Bilibili: a "BiliEnhancer" item above "设置" on the Mine tab
 * (`HomeUserCenterFragment` + `BLRouter`), and a long-press listener on the home top-left avatar. Each opens
 * [InAppSettings] when the settings style is [SettingsStyle.HOST] and it is live, or the settings of [ModuleApp] otherwise.
 */
class SettingsEntry(
    private val xposed: XposedInterface,
    private val log: Logger,
    private val inApp: InAppSettings,
    private val moduleApp: ModuleApp,
    private val minePurify: MinePurifyHook? = null,
    private val viewContext: (View) -> Context? = View::getContext,
    private val findView: (View, Int) -> View? = View::findViewById,
    private val appContext: () -> Context? = ReportSender.Companion::currentApplication,
    private val settingsStyle: () -> SettingsStyle = { Appearance.settingsStyle },
    /** Whether the config is live: only then does the in-app page show true values and save. */
    private val connected: () -> Boolean,
) {
    val points: List<HookPoint> = listOf(MineSectionsPoint(), RoutePoint(), inApp.point, AvatarPoint())

    private inner class MineSectionsPoint : HookPoint(SettingsPoints.MINE_SECTIONS_UPDATE.id, xposed, log) {
        private lateinit var sectionListV2Field: Field
        private lateinit var menuGroupClass: Class<*>
        private lateinit var itemListField: Field
        private lateinit var menuItemCtor: Constructor<*>
        private lateinit var idField: Field
        private lateinit var titleField: Field
        private lateinit var uriField: Field
        private lateinit var iconResIdField: Field
        private lateinit var visibleField: Field
        private lateinit var localDefaultField: Field
        private lateinit var localShowField: Field
        private var registerItemMethod: Method? = null

        private val hostMenu = object : MineMenu<Any, Any> {
            @Suppress("UNCHECKED_CAST")
            override fun itemsOf(group: Any): MutableList<Any>? = itemListField.get(group) as? MutableList<Any>

            override fun uriOf(item: Any): String? = uriField.get(item) as? String
        }

        override fun find(classLoader: ClassLoader): Executable = classLoader.resolve(SettingsPoints.MINE_SECTIONS_UPDATE)

        override fun bind(target: Executable, classLoader: ClassLoader) {
            val accountMine = classLoader.load(SettingsPoints.ACCOUNT_MINE)
            sectionListV2Field = accountMine.publicField("sectionListV2")
            menuGroupClass = classLoader.load(SettingsPoints.MENU_GROUP)
            itemListField = menuGroupClass.publicField("itemList")
            val menuItemClass = classLoader.load(SettingsPoints.MENU_ITEM)
            menuItemCtor = menuItemClass.declaredConstructor().apply { isAccessible = true }
            idField = menuItemClass.publicField("id")
            titleField = menuItemClass.publicField("title")
            uriField = menuItemClass.publicField("uri")
            iconResIdField = menuItemClass.publicField("iconResId")
            visibleField = menuItemClass.publicField("visible")
            localDefaultField = menuItemClass.publicField("localDefault")
            localShowField = menuItemClass.publicField("localShow")
            minePurify?.bind(target, classLoader)
            registerItemMethod = (target.declaringClass.declaredMethods.asSequence() + target.declaringClass.methods.asSequence())
                .distinct()
                .singleOrNull { m ->
                    m.parameterCount == 2 &&
                        m.parameterTypes[0] == menuItemClass &&
                        m.parameterTypes[1] == Boolean::class.javaPrimitiveType &&
                        m.returnType == Void.TYPE
                }?.apply { isAccessible = true }
        }

        override fun intercept(chain: XposedInterface.Chain): Any? {
            val fragment = chain.thisObject
            val accountMine = chain.getArg(0)
            val dataActed = minePurify?.beforeSectionsUpdate(fragment, accountMine) ?: false
            var injectedBefore = false
            if (accountMine != null) {
                try {
                    @Suppress("UNCHECKED_CAST")
                    val groups = sectionListV2Field.get(accountMine) as? List<Any>
                    if (!groups.isNullOrEmpty()) {
                        val injection = MineMenuInjector.insertBeforePreference(
                            hostMenu,
                            groups,
                            SettingsPoints.MINE_PREFERENCE_URI,
                            SettingsPoints.MINE_ENTRY_URI,
                        ) { newMenuItem(fragment) }
                        injectedBefore = injection != MineInjection.NO_TARGET
                    }
                } catch (t: Throwable) {
                    warnOnce("could not inject mine menu entry", t)
                }
            }
            val result = chain.proceed()
            var offline: List<Any>? = null
            if (!injectedBefore && fragment != null) {
                try {
                    offline = findOfflineMenuGroups(fragment)
                } catch (t: Throwable) {
                    warnOnce("could not inject offline mine menu entry", t)
                }
            }
            try {
                minePurify?.afterSectionsUpdate(fragment, dataActed, offline)
            } catch (t: Throwable) {
                warnOnce("could not inject offline mine menu entry", t)
            }
            if (offline != null) {
                try {
                    var created: Any? = null
                    val injection = MineMenuInjector.insertBeforePreference(
                        hostMenu,
                        offline,
                        SettingsPoints.MINE_PREFERENCE_URI,
                        SettingsPoints.MINE_ENTRY_URI,
                    ) { newMenuItem(fragment).also { created = it } }
                    if (injection == MineInjection.INSERTED && created != null) {
                        registerItemMethod?.invoke(fragment, created, true)
                        notifyAdapter(fragment)
                    }
                } catch (t: Throwable) {
                    warnOnce("could not inject offline mine menu entry", t)
                }
            }
            return result
        }

        private fun findOfflineMenuGroups(fragment: Any): List<Any>? =
            firstInstanceField(fragment) { value ->
                val list = (value as? List<*>)?.takeIf { it.isNotEmpty() } ?: return@firstInstanceField null
                if (!list.all { menuGroupClass.isInstance(it) }) return@firstInstanceField null
                @Suppress("UNCHECKED_CAST")
                val groups = list as List<Any>
                groups.takeIf {
                    it.any { g -> hostMenu.itemsOf(g)?.any { item -> hostMenu.uriOf(item) == SettingsPoints.MINE_PREFERENCE_URI } == true }
                }
            }

        private fun notifyAdapter(fragment: Any) {
            firstInstanceField(fragment) { value ->
                val notify = try {
                    value.javaClass.getMethod("notifyDataSetChanged")
                } catch (_: NoSuchMethodException) {
                    null
                } ?: return@firstInstanceField null
                if (notify.parameterCount != 0) return@firstInstanceField null
                notify.invoke(value)
                Unit
            }
        }

        private inline fun <T : Any> firstInstanceField(instance: Any, transform: (Any) -> T?): T? {
            var cls: Class<*>? = instance.javaClass
            while (cls != null && cls != Any::class.java) {
                for (field in cls.declaredFields) {
                    if (Modifier.isStatic(field.modifiers)) continue
                    field.isAccessible = true
                    val value = field.get(instance) ?: continue
                    transform(value)?.let { return it }
                }
                cls = cls.superclass
            }
            return null
        }

        private fun newMenuItem(fragment: Any?): Any {
            val item = menuItemCtor.newInstance()
            val ctx = contextOf(fragment)
            val iconId = if (ctx != null) {
                val pkg = ctx.packageName?.takeIf { it.isNotEmpty() } ?: Contract.HOST_PACKAGE
                ctx.resources?.getIdentifier(SettingsPoints.MINE_ENTRY_ICON_RES, "drawable", pkg) ?: 0
            } else {
                0
            }
            idField.setLong(item, SettingsPoints.MINE_ENTRY_ID)
            titleField.set(item, TITLE)
            uriField.set(item, SettingsPoints.MINE_ENTRY_URI)
            iconResIdField.setInt(item, iconId)
            visibleField.setInt(item, 1)
            localDefaultField.setBoolean(item, true)
            localShowField.setBoolean(item, true)
            return item
        }
    }

    private inner class RoutePoint : HookPoint(SettingsPoints.BLROUTER_ROUTE_TO.id, xposed, log) {
        private lateinit var getTargetUri: Method
        private lateinit var codeOk: Any
        private lateinit var responseCtor: Constructor<*>

        override fun find(classLoader: ClassLoader): Executable = classLoader.resolve(SettingsPoints.BLROUTER_ROUTE_TO)

        override fun bind(target: Executable, classLoader: ClassLoader) {
            val requestClass = classLoader.load(SettingsPoints.ROUTE_REQUEST)
            getTargetUri = requestClass.publicMethod("getTargetUri")
            val responseClass = classLoader.load(SettingsPoints.ROUTE_RESPONSE)
            val codeClass = classLoader.load("${SettingsPoints.ROUTE_RESPONSE}\$Code")
            codeOk = try {
                codeClass.getField("OK").get(null)!!
            } catch (_: NoSuchFieldException) {
                throw HookMissing("field ${codeClass.name}.OK")
            }
            responseCtor = try {
                responseClass.getConstructor(codeClass, requestClass)
            } catch (_: NoSuchMethodException) {
                throw HookMissing("constructor ${responseClass.name}(${codeClass.simpleName}, ${requestClass.simpleName})")
            }
        }

        override fun intercept(chain: XposedInterface.Chain): Any? {
            val request = chain.getArg(0) ?: return chain.proceed()
            val uri = try {
                getTargetUri.invoke(request)?.toString()
            } catch (_: Throwable) {
                null
            }
            val style = when (uri) {
                SettingsPoints.MINE_ENTRY_URI -> settingsStyle()
                SettingsPoints.HOST_SETTINGS_LINK -> SettingsStyle.HOST
                else -> return chain.proceed()
            }
            val context = (chain.getArg(1) as? Context) ?: appContext()
            if (context != null) {
                try {
                    open(context, style)
                } catch (t: Throwable) {
                    warnOnce("could not open settings from mine menu", t)
                }
            }
            return responseCtor.newInstance(codeOk, request)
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

    private fun contextOf(fragment: Any?): Context? {
        if (fragment == null) return appContext()
        val fromMethod = try {
            fragment.javaClass.getMethod("getContext").invoke(fragment) as? Context
        } catch (_: Throwable) {
            null
        }
        return fromMethod ?: activityOf(fragment) ?: appContext()
    }

    private fun activityOf(fragment: Any): Activity? = try {
        fragment.javaClass.getMethod("getActivity").invoke(fragment) as? Activity
    } catch (_: Throwable) {
        null
    }

    private fun open(context: Context, style: SettingsStyle = settingsStyle()) {
        if (style == SettingsStyle.HOST && connected() && inApp.point.status.isInstalled && inApp.open(context)) return
        moduleApp.openSettings(context)
    }

    private fun Class<*>.publicField(name: String): Field =
        try {
            getField(name)
        } catch (_: NoSuchFieldException) {
            throw HookMissing("field ${this.name}.$name")
        }

    private companion object {
        const val TITLE = "BiliEnhancer"
    }
}
