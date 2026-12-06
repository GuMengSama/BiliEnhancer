package io.github.bilienhancer.hook

import android.content.Context

/**
 * The host's `androidx.preference` reached by reflection, since the module does not link against it.
 * The names are kept in 9.21.0 (jadx: `androidx/preference/Preference.java`, `PreferenceGroup.java`).
 */
class HostPreferences(classLoader: ClassLoader) {
    private val preference = classLoader.load("androidx.preference.Preference")
    private val group = classLoader.load("androidx.preference.PreferenceGroup")
    private val setKey = preference.publicMethod("setKey", String::class.java)
    private val setTitle = preference.publicMethod("setTitle", CharSequence::class.java)
    private val setIconSpaceReserved = preference.publicMethod("setIconSpaceReserved", Boolean::class.javaPrimitiveType!!)
    private val getContext = preference.publicMethod("getContext")
    private val addPreference = group.publicMethod("addPreference", preference)

    /** Names [node] and takes away the blank space the host keeps for an icon. */
    fun label(node: Any, key: String, title: CharSequence?) {
        setKey.invoke(node, key)
        setTitle.invoke(node, title)
        setIconSpaceReserved.invoke(node, false)
    }

    fun contextOf(node: Any): Context = getContext.invoke(node) as Context

    fun add(group: Any, node: Any) {
        addPreference.invoke(group, node)
    }
}
