package io.github.bilienhancer.hook

import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/** Calls Bilibili's own Compose, for the parts of the new page that only it draws. */
internal class HostCompose(val loader: ClassLoader) {
    val modifierType = loader.load("androidx.compose.ui.Modifier")
    val composerType = loader.load("androidx.compose.runtime.Composer")
    private val none = modifierType.getField("Companion").get(null)!!
    private val unit = loader.load("kotlin.Unit").getField("INSTANCE").get(null)!!
    private val invoke = (0..3).map { arity -> function(arity).publicMethod("invoke", *Array(arity) { Any::class.java }) }

    fun function(arity: Int): Class<*> = loader.load("kotlin.jvm.functions.Function$arity")

    /** A function of [arity] parameters, composable when Compose calls it as one, that runs [body]. */
    fun lambda(arity: Int, body: (List<Any?>) -> Unit): Any =
        Proxy.newProxyInstance(loader, arrayOf(function(arity)), Lambda(unit, body))

    fun isLambda(value: Any): Boolean = Proxy.isProxyClass(value.javaClass) && Proxy.getInvocationHandler(value) is Lambda

    fun run(function: Any, vararg args: Any?): Any? = invoke[args.size].callHost(function, *args)

    /** A modifier that fills the size, or only the width. */
    fun fill(widthOnly: Boolean): Any {
        val name = if (widthOnly) "fillMaxWidth\$default" else "fillMaxSize\$default"
        return loader.load("androidx.compose.foundation.layout.SizeKt")
            .publicMethod(name, modifierType, Float::class.java, Int::class.java, Any::class.java).callHost(null, none, 1f, 0, null)!!
    }

    private class Lambda(private val unit: Any, private val body: (List<Any?>) -> Unit) : InvocationHandler {
        override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any = when (method.name) {
            "equals" -> proxy === args!![0]
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "BiliEnhancer"
            else -> {
                body(args.orEmpty().asList())
                unit
            }
        }
    }
}

/** What the host throws goes on as it was thrown, because Compose tells some of it apart. */
internal fun Method.callHost(receiver: Any?, vararg args: Any?): Any? =
    try {
        invoke(receiver, *args)
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }
