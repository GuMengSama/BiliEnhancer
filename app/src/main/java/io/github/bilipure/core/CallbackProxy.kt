package io.github.bilipure.core

import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy

object CallbackProxy {
    /**
     * Wraps [original] in a [Proxy] of the interface [type]. `onNext(byte[])` runs [rewrite] on the bytes first.
     * Every other method, default methods and `Object` methods included, forwards to [original] unchanged.
     * If [rewrite] throws, the original bytes are forwarded, so a bad rule never loses a reply.
     */
    fun <T : Any> wrapOnNext(type: Class<T>, original: T, rewrite: (ByteArray) -> ByteArray): T {
        require(type.isInterface) { "$type is not an interface" }
        val handler = InvocationHandler { _, method, args ->
            val forwarded = if (isOnNext(method) && args?.get(0) is ByteArray) {
                val bytes = args[0] as ByteArray
                arrayOf<Any?>(try { rewrite(bytes) } catch (_: Throwable) { bytes })
            } else {
                args
            }
            try {
                method.invoke(original, *(forwarded ?: emptyArray()))
            } catch (e: InvocationTargetException) {
                throw e.targetException
            }
        }
        return checkNotNull(type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type), handler)))
    }

    private fun isOnNext(method: Method) =
        method.name == "onNext" && method.parameterCount == 1 && method.parameterTypes[0] == ByteArray::class.java
}
