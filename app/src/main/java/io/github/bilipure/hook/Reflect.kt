package io.github.bilipure.hook

import io.github.bilipure.core.MethodRef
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

internal fun ClassLoader.loadType(name: String): Class<*> = PRIMITIVES[name] ?: load(name)

/** The method [ref] names, declared by its class. Throws [HookMissing] when the class or the method is not in this host build. */
internal fun ClassLoader.resolve(ref: MethodRef): Method =
    load(ref.className).declaredMethod(ref.name, *ref.params.map { loadType(it) }.toTypedArray())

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
