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
