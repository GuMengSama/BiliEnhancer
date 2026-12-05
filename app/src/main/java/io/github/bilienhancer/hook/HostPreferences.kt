package io.github.bilienhancer.hook

import android.content.Context
import android.content.Intent
import io.github.bilienhancer.core.PreferenceTree
import java.lang.reflect.Constructor
import java.lang.reflect.Method

/**
 * The host's `androidx.preference` reached by reflection, since the module does not link against it.
 * The names are kept in 9.21.0 (jadx: `androidx/preference/Preference.java`, `PreferenceGroup.java`).
 */
class HostPreferences(classLoader: ClassLoader) : PreferenceTree<Any> {
    private val preference = classLoader.load("androidx.preference.Preference")
    private val group = classLoader.load("androidx.preference.PreferenceGroup")
    private val constructor: Constructor<*> = try {
        preference.getConstructor(Context::class.java)
    } catch (_: NoSuchMethodException) {
        throw HookMissing("constructor androidx.preference.Preference(Context)")
    }
    private val getFragment = preference.publicMethod("getFragment")
    private val getKey = preference.publicMethod("getKey")
    private val getParent = preference.publicMethod("getParent")
    private val getOrder = preference.publicMethod("getOrder")
    private val setOrder = preference.publicMethod("setOrder", Int::class.javaPrimitiveType!!)
    private val setKey = preference.publicMethod("setKey", String::class.java)
    private val setTitle = preference.publicMethod("setTitle", CharSequence::class.java)
    private val setIconSpaceReserved = preference.publicMethod("setIconSpaceReserved", Boolean::class.javaPrimitiveType!!)
    private val setIntent = preference.publicMethod("setIntent", Intent::class.java)
    private val getContext = preference.publicMethod("getContext")
    private val addPreference = group.publicMethod("addPreference", preference)
    private val getPreferenceCount = group.publicMethod("getPreferenceCount")
    private val getPreference = group.publicMethod("getPreference", Int::class.javaPrimitiveType!!)

    /** A plain preference in the context of [like], so it takes the host's theme. */
    fun create(like: Any, key: String, title: String, intent: Intent): Any {
        val node = constructor.newInstance(getContext.invoke(like) as Context)
        label(node, key, title)
        setIntent.invoke(node, intent)
        return node
    }

    /** Names [node] and takes away the blank space the host keeps for an icon. */
    fun label(node: Any, key: String, title: CharSequence?) {
        setKey.invoke(node, key)
        setTitle.invoke(node, title)
        setIconSpaceReserved.invoke(node, false)
    }

    fun contextOf(node: Any): Context = getContext.invoke(node) as Context

    override fun children(node: Any): List<Any> {
        if (!group.isInstance(node)) return emptyList()
        return List(getPreferenceCount.invoke(node) as Int) { getPreference.invoke(node, it)!! }
    }

    override fun fragmentOf(node: Any) = getFragment.invoke(node) as String?
    override fun keyOf(node: Any) = getKey.invoke(node) as String?
    override fun parentOf(node: Any) = getParent.invoke(node)
    override fun orderOf(node: Any) = getOrder.invoke(node) as Int
    override fun setOrder(node: Any, order: Int) {
        setOrder.invoke(node, order)
    }

    override fun add(group: Any, node: Any) {
        addPreference.invoke(group, node)
    }
}
