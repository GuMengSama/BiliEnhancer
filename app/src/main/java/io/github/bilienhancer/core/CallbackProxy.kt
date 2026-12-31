package io.github.bilienhancer.core

import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

object CallbackProxy {
    /**
     * Wraps [original] in a [Proxy] of the interface [type]. `onNext(byte[])` runs [rewrite] on the bytes first.
     * `onError(error)` asks [recover] first: bytes it returns arrive as `onNext` then `onCompleted`, and null forwards
     * the error. The host ends a failed call with an `onCompleted` too, and a recovered one drops it. Every other method,
     * default methods and `Object` methods included, forwards to [original] unchanged. If [rewrite] or [recover] throws, the original reply or
     * error is forwarded, so a bad rule never loses one.
     */
    fun <T : Any> wrapOnNext(type: Class<T>, original: T, recover: (error: Any?) -> ByteArray? = { null }, rewrite: (ByteArray) -> ByteArray): T {
        require(type.isInterface) { "$type is not an interface" }
        return proxy(type, OnNextHandler(type, original, recover, rewrite))
    }

    /**
     * Hands [start] a callback of its own for another call and blocks until that call ends. Null when it failed or took
     * longer than [timeoutMs]. The methods that say neither go to [original].
     */
    fun <T : Any> await(type: Class<T>, original: T, timeoutMs: Long, start: (T) -> Unit): ByteArray? {
        val reply = CompletableFuture<ByteArray?>()
        start(proxy(type, AwaitHandler(original, reply)))
        return try { reply.get(timeoutMs, TimeUnit.MILLISECONDS) } catch (_: TimeoutException) { null }
    }

    private fun <T : Any> proxy(type: Class<T>, handler: Handler): T =
        checkNotNull(type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type), handler)))

    /**
     * True for a proxy made here. The host retries a call by invoking the same method again with the same
     * callback, so an adapter must not wrap a wrapper, or the rules would run twice on the reply.
     */
    fun isWrapped(candidate: Any?): Boolean =
        candidate != null && Proxy.isProxyClass(candidate.javaClass) && Proxy.getInvocationHandler(candidate) is Handler

    private abstract class Handler(private val original: Any) : InvocationHandler {
        protected fun call(method: Method, args: Array<out Any?>?): Any? =
            try {
                method.invoke(original, *(args ?: emptyArray()))
            } catch (e: InvocationTargetException) {
                throw e.targetException
            }

        protected fun isOnNext(method: Method) =
            method.name == "onNext" && method.parameterCount == 1 && method.parameterTypes[0] == ByteArray::class.java
    }

    private class AwaitHandler(original: Any, private val reply: CompletableFuture<ByteArray?>) : Handler(original) {
        override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? {
            when {
                isOnNext(method) -> reply.complete(args?.get(0) as? ByteArray)
                method.name == "onError" || method.name == "onCompleted" -> reply.complete(null)
                else -> return call(method, args)
            }
            return null
        }
    }

    private class OnNextHandler(
        private val type: Class<*>,
        original: Any,
        private val recover: (Any?) -> ByteArray?,
        private val rewrite: (ByteArray) -> ByteArray,
    ) : Handler(original) {
        @Volatile private var recovered = false

        override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? {
            if (recovered && method.name == "onCompleted") return null
            if (method.name == "onError" && method.parameterCount == 1) {
                val reply = try { recover(args?.get(0)) } catch (_: Throwable) { null }
                if (reply != null) {
                    recovered = true
                    call(type.getMethod("onNext", ByteArray::class.java), arrayOf(reply))
                    return call(type.getMethod("onCompleted"), null)
                }
            }
            val forwarded = if (isOnNext(method) && args?.get(0) is ByteArray) {
                val bytes = args[0] as ByteArray
                arrayOf<Any?>(try { rewrite(bytes) } catch (_: Throwable) { bytes })
            } else {
                args
            }
            return call(method, forwarded)
        }
    }
}
