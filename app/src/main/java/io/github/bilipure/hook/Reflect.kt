package io.github.bilipure.hook

import android.content.pm.ApplicationInfo
import io.github.bilipure.core.DexMethod
import io.github.bilipure.core.MethodRef
import java.lang.reflect.Executable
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

internal fun ClassLoader.resolve(ref: MethodRef): Method =
    load(ref.className).declaredMethod(ref.name, *ref.params.map { loadType(it) }.toTypedArray())

internal fun ClassLoader.resolve(method: DexMethod): Executable {
    val owner = load(method.className)
    val params = method.params.map { loadType(it) }.toTypedArray()
    if (method.name == "<init>") {
        return try {
            owner.getDeclaredConstructor(*params)
        } catch (_: NoSuchMethodException) {
            throw HookMissing("constructor ${owner.name}(${params.joinToString { it.simpleName }})")
        }
    }
    return owner.declaredMethods.firstOrNull {
        it.name == method.name && it.parameterTypes.contentEquals(params) && it.returnType.name == method.returnType
    } ?: throw HookMissing("method ${owner.name}.${method.name}(${params.joinToString { it.simpleName }}) returning ${method.returnType}")
}

internal fun Executable.show(): String = "${declaringClass.name}.${if (this is Method) name else "<init>"}(${parameterTypes.joinToString(",") { it.name }})"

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

/** `versionCode` is @hide on [ApplicationInfo]. Null when the framework blocks the field or the value is no version. */
internal fun ApplicationInfo.hostVersionCode(): Long? =
    try {
        ApplicationInfo::class.java.getField("versionCode").getInt(this).toLong().takeIf { it > 0 }
    } catch (_: Throwable) {
        null
    }
