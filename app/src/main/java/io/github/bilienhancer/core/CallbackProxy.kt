package io.github.bilienhancer.core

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
        return checkNotNull(type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type), OnNextHandler(original, rewrite))))
    }

    /**
     * True for a proxy made by [wrapOnNext]. The host retries a call by invoking the same method again with the same
     * callback, so an adapter must not wrap a wrapper, or the rules would run twice on the reply.
     */
    fun isWrapped(candidate: Any?): Boolean =
        candidate != null && Proxy.isProxyClass(candidate.javaClass) && Proxy.getInvocationHandler(candidate) is OnNextHandler

    private class OnNextHandler(private val original: Any, private val rewrite: (ByteArray) -> ByteArray) : InvocationHandler {
        override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? {
            val forwarded = if (isOnNext(method) && args?.get(0) is ByteArray) {
                val bytes = args[0] as ByteArray
                arrayOf<Any?>(try { rewrite(bytes) } catch (_: Throwable) { bytes })
            } else {
                args
            }
            return try {
                method.invoke(original, *(forwarded ?: emptyArray()))
            } catch (e: InvocationTargetException) {
                throw e.targetException
            }
        }

        private fun isOnNext(method: Method) =
            method.name == "onNext" && method.parameterCount == 1 && method.parameterTypes[0] == ByteArray::class.java
    }
}
