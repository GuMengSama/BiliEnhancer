package io.github.bilienhancer.hook

import io.github.bilienhancer.core.AdapterKind
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.Router
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * Hooks `Json.decodeFromString(DeserializationStrategy, String)` and edits the JSON text before kotlinx decodes it.
 * Nested objects are not decoded through it, so the rule's type is either the root or the `data` field of a root
 * envelope, Bilibili's `{"code", "message", "data"}` response shape.
 */
class KxAdapter(xposed: XposedInterface, private val router: Router, log: Logger) : HookPoint(AdapterKind.KX.id, xposed, log) {
    private lateinit var getDescriptor: Method
    private lateinit var getSerialName: Method
    private lateinit var getElementIndex: Method
    private lateinit var getElementDescriptor: Method

    // Keyed by serial name, not by descriptor: ktor builds a new descriptor per request, and hashing it on every decode
    // cost 40 to 60 ms of cold start. Element names do not depend on type arguments, so `Envelope<A>` and
    // `Envelope<B>` share the index.
    private val dataIndex = ConcurrentHashMap<String, Int>()

    override fun find(classLoader: ClassLoader): Executable {
        val strategy = classLoader.load("kotlinx.serialization.DeserializationStrategy")
        val target = classLoader.load("kotlinx.serialization.json.Json").publicMethod("decodeFromString", strategy, String::class.java)
        getDescriptor = strategy.publicMethod("getDescriptor")
        val descriptor = getDescriptor.returnType
        getSerialName = descriptor.publicMethod("getSerialName")
        getElementIndex = descriptor.publicMethod("getElementIndex", String::class.java)
        getElementDescriptor = descriptor.publicMethod("getElementDescriptor", Int::class.javaPrimitiveType!!)
        return target
    }

    override fun intercept(chain: XposedInterface.Chain): Any? {
        if (!router.isActive(AdapterKind.KX)) return chain.proceed()
        val args = try {
            rewrite(chain.args)
        } catch (t: Throwable) {
            warnOnce("could not read the serial name", t)
            null
        }
        return if (args == null) chain.proceed() else chain.proceed(args)
    }

    private fun rewrite(args: List<Any?>): Array<Any?>? {
        val strategy = args[0] ?: return null
        val text = args[1] as? String ?: return null
        val descriptor = getDescriptor.invoke(strategy) ?: return null
        val name = serialName(descriptor)
        router.trace(AdapterKind.KX, name, "kotlinx")
        val edited = if (router.kxWanted(name)) {
            router.applyKx(name, text, null)
        } else {
            val index = dataIndex.getOrPut(name) { indexOfData(descriptor) }
            if (index < 0) return null
            val type = serialName(getElementDescriptor.invoke(descriptor, index)!!)
            if (!router.kxWanted(type)) return null
            router.applyKx(type, text, DATA)
        }
        return if (edited === text) null else arrayOf(strategy, edited)
    }

    /** List, map and primitive descriptors throw on a name lookup instead of answering "no such element". */
    private fun indexOfData(descriptor: Any): Int =
        try {
            getElementIndex.invoke(descriptor, DATA) as Int
        } catch (_: InvocationTargetException) {
            -1
        }

    /** Nullable types carry a trailing `?`. */
    private fun serialName(descriptor: Any): String = (getSerialName.invoke(descriptor) as String).removeSuffix("?")

    private companion object {
        const val DATA = "data"
    }
}
