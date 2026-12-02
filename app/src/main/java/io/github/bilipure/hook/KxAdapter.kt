package io.github.bilipure.hook

import io.github.bilipure.core.AdapterKind
import io.github.bilipure.core.Logger
import io.github.bilipure.core.Router
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * Hooks `Json.decodeFromString(DeserializationStrategy, String)` and edits the JSON text before kotlinx decodes it.
 * Nested objects are not decoded through it, so the rule's type is either the root or a direct field of the root
 * (an envelope's `data`).
 */
class KxAdapter(xposed: XposedInterface, router: Router, log: Logger) : Adapter(AdapterKind.KX, xposed, router, log) {
    private class RoutedField(val field: String, val serialName: String)

    private lateinit var getDescriptor: Method
    private lateinit var getSerialName: Method
    private lateinit var getElementsCount: Method
    private lateinit var getElementName: Method
    private lateinit var getElementDescriptor: Method

    // kotlinx descriptors compare by content, so one entry serves every `Envelope<A>` decode and generic envelopes do not grow the map.
    private val routedFields = ConcurrentHashMap<Any, List<RoutedField>>()

    override fun attach(classLoader: ClassLoader) {
        val strategy = classLoader.load("kotlinx.serialization.DeserializationStrategy")
        val target = classLoader.load("kotlinx.serialization.json.Json").publicMethod("decodeFromString", strategy, String::class.java)
        getDescriptor = strategy.publicMethod("getDescriptor")
        val descriptor = getDescriptor.returnType
        getSerialName = descriptor.publicMethod("getSerialName")
        getElementsCount = descriptor.publicMethod("getElementsCount")
        getElementName = descriptor.publicMethod("getElementName", Int::class.javaPrimitiveType!!)
        getElementDescriptor = descriptor.publicMethod("getElementDescriptor", Int::class.javaPrimitiveType!!)
        xposed.hook(target).intercept { chain ->
            callCount.incrementAndGet()
            if (!router.isActive(AdapterKind.KX)) return@intercept chain.proceed()
            val args = try {
                rewrite(chain.args)
            } catch (t: Throwable) {
                warnOnce("could not read the serial name", t)
                null
            }
            if (args == null) chain.proceed() else chain.proceed(args)
        }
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
            val field = routedFields.computeIfAbsent(descriptor, ::walk).firstOrNull { router.kxWanted(it.serialName) } ?: return null
            router.applyKx(field.serialName, text, field.field)
        }
        return if (edited === text) null else arrayOf(strategy, edited)
    }

    private fun walk(descriptor: Any): List<RoutedField> =
        (0 until getElementsCount.invoke(descriptor) as Int).mapNotNull { i ->
            val type = serialName(getElementDescriptor.invoke(descriptor, i)!!)
            if (router.kxRouted(type)) RoutedField(getElementName.invoke(descriptor, i) as String, type) else null
        }

    /** Nullable types carry a trailing `?`. */
    private fun serialName(descriptor: Any): String = (getSerialName.invoke(descriptor) as String).removeSuffix("?")
}
