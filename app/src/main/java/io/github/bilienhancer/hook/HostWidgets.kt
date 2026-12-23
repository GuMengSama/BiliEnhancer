package io.github.bilienhancer.hook

import android.content.Context
import android.graphics.drawable.Drawable
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * The host's own preference widgets, reached by reflection and built in the context of an existing node so they
 * take the host's theme. R8 renamed much of androidx.preference in 9.21.0, so this uses only what it kept: plain
 * and category and switch preferences, no list or text preferences. A listener interface is renamed, so its type comes
 * from the setter's parameter (jadx: `androidx/preference/Preference.java`, `PreferenceGroup.java`, `TwoStatePreference.java`).
 */
class HostWidgets(classLoader: ClassLoader, private val prefs: HostPreferences) {
    private val preference = classLoader.load("androidx.preference.Preference")
    private val group = classLoader.load("androidx.preference.PreferenceGroup")
    private val twoState = classLoader.load("androidx.preference.TwoStatePreference")
    private val plainCtor = classLoader.contextConstructor("androidx.preference.Preference")
    private val categoryCtor = classLoader.contextConstructor("androidx.preference.PreferenceCategory")
    private val switchCtor = classLoader.contextConstructor("androidx.preference.SwitchPreferenceCompat")
    private val setSummary = preference.publicMethod("setSummary", CharSequence::class.java)
    private val setEnabled = preference.publicMethod("setEnabled", Boolean::class.javaPrimitiveType!!)
    private val setPersistent = preference.publicMethod("setPersistent", Boolean::class.javaPrimitiveType!!)
    private val setChecked = twoState.publicMethod("setChecked", Boolean::class.javaPrimitiveType!!)
    private val getChecked = twoState.publicMethod("isChecked")
    private val removeAll = group.publicMethod("removeAll")
    private val setOnChange = preference.listenerSetter("setOnPreferenceChangeListener")
    private val setOnClick = preference.listenerSetter("setOnPreferenceClickListener")
    private val setIcon: Method? = preference.methods.singleOrNull {
        it.name == "setIcon" && it.parameterCount == 1 && it.parameterTypes[0] == Drawable::class.java
    }

    fun plain(like: Any, key: String, title: String, summary: String?): Any = made(plainCtor, like, key, title, summary)

    fun switch(like: Any, key: String, title: String, summary: String?): Any = made(switchCtor, like, key, title, summary)

    /** A group with a [title], or a bare gap when it has none. */
    fun category(like: Any, key: String, title: String?): Any = made(categoryCtor, like, key, title, null)

    fun summary(node: Any, text: CharSequence) {
        setSummary.invoke(node, text)
    }

    fun icon(node: Any, drawable: Drawable?) {
        setIcon?.invoke(node, drawable)
    }

    fun enabled(node: Any, on: Boolean) {
        setEnabled.invoke(node, on)
    }

    /** Only once [node] is in its group: the host reads the saved value of a preference when it joins one. */
    fun checked(node: Any, on: Boolean) {
        setChecked.invoke(node, on)
    }

    fun isChecked(node: Any): Boolean = getChecked.invoke(node) as Boolean

    fun clear(parent: Any) {
        removeAll.invoke(parent)
    }

    fun add(parent: Any, node: Any) = prefs.add(parent, node)

    /** [onChange] gets the value the user chose and says whether the host may keep it. */
    fun onChange(node: Any, onChange: (Any?) -> Boolean) {
        listen(setOnChange, node) { args -> onChange(args.getOrNull(1)) }
    }

    fun onClick(node: Any, onClick: () -> Unit) {
        listen(setOnClick, node) {
            onClick()
            true
        }
    }

    private fun made(constructor: Constructor<*>, like: Any, key: String, title: String?, summary: String?): Any {
        val node = constructor.newInstance(prefs.contextOf(like))
        prefs.label(node, key, title)
        setPersistent.invoke(node, false)
        if (summary != null) setSummary.invoke(node, summary)
        return node
    }

    private fun listen(setter: Method, node: Any, handle: (Array<Any?>) -> Boolean) {
        val type = setter.parameterTypes[0]
        val listener = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
            when {
                method.declaringClass != Any::class.java -> handle(args ?: emptyArray())
                method.name == "equals" -> proxy === args!![0]
                method.name == "hashCode" -> System.identityHashCode(proxy)
                else -> "BiliEnhancer listener"
            }
        }
        setter.invoke(node, listener)
    }
}

private fun ClassLoader.contextConstructor(name: String): Constructor<*> =
    try {
        load(name).getConstructor(Context::class.java)
    } catch (_: NoSuchMethodException) {
        throw HookMissing("constructor $name(Context)")
    }

private fun Class<*>.listenerSetter(name: String): Method =
    methods.singleOrNull { it.name == name && it.parameterCount == 1 } ?: throw HookMissing("method ${this.name}.$name(listener)")
