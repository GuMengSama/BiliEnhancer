package io.github.bilipure.hook

import java.lang.reflect.Method

/** The hook point is not in this host build. [what] names the missing piece. */
class HookMissing(val what: String) : Exception(what)

internal fun ClassLoader.load(name: String): Class<*> =
    try {
        Class.forName(name, false, this)
    } catch (_: ClassNotFoundException) {
        throw HookMissing("class $name")
    }

private val PRIMITIVES: Map<String, Class<*>> = mapOf(
    "boolean" to java.lang.Boolean.TYPE, "byte" to java.lang.Byte.TYPE, "char" to Character.TYPE,
    "short" to java.lang.Short.TYPE, "int" to Integer.TYPE, "long" to java.lang.Long.TYPE,
    "float" to java.lang.Float.TYPE, "double" to java.lang.Double.TYPE,
)

/** [name] is a binary class name, or a primitive's keyword. */
internal fun ClassLoader.loadType(name: String): Class<*> = PRIMITIVES[name] ?: load(name)

internal fun Class<*>.publicMethod(name: String, vararg params: Class<*>): Method =
    try {
        getMethod(name, *params)
    } catch (_: NoSuchMethodException) {
        throw HookMissing("method ${this.name}.$name(${params.joinToString { it.simpleName }})")
    }

internal fun Class<*>.declaredMethod(name: String, vararg params: Class<*>): Method =
    try {
        getDeclaredMethod(name, *params)
    } catch (_: NoSuchMethodException) {
        throw HookMissing("method ${this.name}.$name(${params.joinToString { it.simpleName }})")
    }
