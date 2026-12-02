package io.github.bilipure.hook

import io.github.bilipure.core.AdapterKind
import io.github.bilipure.core.Logger
import io.github.bilipure.core.Router
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method

/**
 * Hooks `StreamingJsonDecoder.decodeSerializableValue(DeserializationStrategy)` and routes each decoded value by
 * its serial name. It runs once per nested object, so [calls] doubles as the cold-start cost figure.
 */
class KxAdapter(xposed: XposedInterface, router: Router, log: Logger) : Adapter(AdapterKind.KX, xposed, router, log) {
    private lateinit var getDescriptor: Method
    private lateinit var getSerialName: Method

    override fun attach(classLoader: ClassLoader) {
        val strategy = classLoader.load("kotlinx.serialization.DeserializationStrategy")
        val decoder = classLoader.load("kotlinx.serialization.json.internal.StreamingJsonDecoder")
        val target = try {
            decoder.getDeclaredMethod("decodeSerializableValue", strategy)
        } catch (_: NoSuchMethodException) {
            throw HookMissing("method ${decoder.name}.decodeSerializableValue(DeserializationStrategy)")
        }
        getDescriptor = strategy.publicMethod("getDescriptor")
        getSerialName = getDescriptor.returnType.publicMethod("getSerialName")
        xposed.hook(target).intercept { chain ->
            callCount.incrementAndGet()
            val result = chain.proceed()
            if (result == null || !router.isActive(AdapterKind.KX)) return@intercept result
            try {
                val name = getSerialName.invoke(getDescriptor.invoke(chain.getArg(0))) as String
                router.trace(AdapterKind.KX, name, "kotlinx")
                router.applyKx(name, result)
            } catch (t: Throwable) {
                warnOnce("could not read the serial name", t)
                result
            }
        }
    }
}
