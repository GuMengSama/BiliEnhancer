package io.github.bilienhancer.core

import java.lang.reflect.Method

class RecordingLogger : Logger {
    val infos = ArrayList<String>()
    val warns = ArrayList<String>()
    val errors = ArrayList<String>()
    val throwables = ArrayList<Throwable>()

    override fun info(message: String) {
        infos.add(message)
    }

    override fun warn(message: String, error: Throwable?) {
        warns.add(message)
        error?.let { throwables.add(it) }
    }

    override fun error(message: String, error: Throwable?) {
        errors.add(message)
    }
}

fun foundAt(descriptor: String) = Location.Found(checkNotNull(DexMethod.parse(descriptor)) { "not a descriptor: $descriptor" })

fun foundAt(method: Method) =
    Location.Found(DexMethod(method.declaringClass.name, method.name, method.parameterTypes.map { it.name }, method.returnType.name))

/** Flag source backed by a map. Missing keys fall back to the feature default. */
fun flags(vararg pairs: Pair<String, Boolean>) = FlagSource { key, default -> pairs.toMap()[key] ?: default }

/** Flag source backed by maps, for the features' [Setting]s. Missing keys fall back to the default. */
fun flags(booleans: Map<String, Boolean> = emptyMap(), ints: Map<String, Int> = emptyMap(), strings: Map<String, String> = emptyMap()) = object : FlagSource {
    override fun getBoolean(key: String, default: Boolean) = booleans[key] ?: default

    override fun getInt(key: String, default: Int) = ints[key] ?: default

    override fun getString(key: String, default: String?) = strings[key] ?: default
}

fun resourceText(name: String): String =
    checkNotNull(RecordingLogger::class.java.classLoader?.getResource(name)) { "no test resource $name" }.readText()

fun installedPoints(vararg methods: MethodRef): Map<String, PointStatus> =
    (AdapterKind.entries.filter { it != AdapterKind.METHOD }.map { it.id } + methods.map { it.id }).associateWith { PointStatus.Installed(Locator.NAME) }
