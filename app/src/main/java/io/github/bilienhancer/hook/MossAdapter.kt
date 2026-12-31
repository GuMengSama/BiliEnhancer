package io.github.bilienhancer.hook

import io.github.bilienhancer.core.AdapterKind
import io.github.bilienhancer.core.CallbackProxy
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.Router
import io.github.bilienhancer.core.RpcNameReader
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Hooks `GrpcEngine`'s one unary entry `a(aiz0, bhz0, byte[], bnt0, qhz0)`, which both the Java and the KMP
 * Moss stacks reach. The callback `bnt0` is wrapped so `onNext(byte[])` sees the reply bytes. `qhz0 != null`
 * means the call is gRPC-over-REST and the bytes are JSON, so those calls are only traced. The engine retries by
 * calling the same method again with the same callback, which by then is already wrapped.
 */
class MossAdapter(
    xposed: XposedInterface,
    private val router: Router,
    log: Logger,
    private val dump: ((rpc: String, reply: ByteArray) -> Unit)? = null,
) : HookPoint(AdapterKind.MOSS.id, xposed, log) {
    private lateinit var callbackType: Class<*>
    private lateinit var names: RpcNameReader

    override fun find(classLoader: ClassLoader): Executable =
        classLoader.load(ENGINE).declaredMethods.singleOrNull(::isUnaryCall)
            ?: throw HookMissing("one public non-static method of $ENGINE with 5 parameters and byte[] third")

    override fun bind(target: Executable, classLoader: ClassLoader) {
        if (target !is Method || !isUnaryCall(target)) {
            throw HookMissing("${target.show()} is not a public non-static method with 5 parameters and byte[] third")
        }
        callbackType = target.parameterTypes[3]
        if (!callbackType.isInterface) throw HookMissing("callback parameter of ${target.name} is not an interface: $callbackType")
        names = calibrate(classLoader, target.parameterTypes[1])
    }

    private fun isUnaryCall(method: Method) =
        Modifier.isPublic(method.modifiers) && !Modifier.isStatic(method.modifiers) && !method.isBridge && !method.isSynthetic &&
            method.parameterCount == 5 && method.parameterTypes[2] == ByteArray::class.java

    override fun intercept(chain: XposedInterface.Chain): Any? {
        if (!router.isActive(AdapterKind.MOSS)) return chain.proceed()
        val args = try {
            rewriteCallback(chain)
        } catch (t: Throwable) {
            warnOnce("could not wrap the callback", t)
            null
        }
        return if (args == null) chain.proceed() else chain.proceed(args)
    }

    /** Returns the arguments with the callback wrapped, or null to leave the call alone. */
    private fun rewriteCallback(chain: XposedInterface.Chain): Array<Any?>? {
        val args = chain.args
        val request = args[2] as? ByteArray ?: return null
        val rpc = names.read(args[1] ?: return null)
        if (args[4] != null) {
            router.trace(AdapterKind.MOSS, rpc, "REST", request.size, "req")
            return null
        }
        router.trace(AdapterKind.MOSS, rpc, "gRPC", request.size, "req")
        val callback = args[3] ?: return null
        if (CallbackProxy.isWrapped(callback) || !router.mossWanted(rpc)) return null
        val call = router.prepareMoss(rpc, request)
        // The chain is over by the time a refusal comes.
        val method = chain.executable as Method
        val engine = chain.thisObject
        val original = args.toTypedArray()
        val send = { other: ByteArray -> send(method, engine, original.clone(), other) }
        @Suppress("UNCHECKED_CAST")
        val wrapped = CallbackProxy.wrapOnNext(callbackType as Class<Any>, callback, { error -> refusal(error)?.let { call?.recover(it, send) } }) { reply ->
            router.trace(AdapterKind.MOSS, rpc, "gRPC", reply.size, "resp")
            dumpReply(rpc, reply)
            call?.reply(reply) ?: router.applyMoss(rpc, reply)
        }
        return args.toTypedArray().also {
            it[2] = call?.request ?: request
            it[3] = wrapped
        }
    }

    /** Makes the call of [args] again with [request]. The hook sees that call too, and knows its callback for one of ours. */
    private fun send(method: Method, engine: Any?, args: Array<Any?>, request: ByteArray): ByteArray? = try {
        @Suppress("UNCHECKED_CAST")
        CallbackProxy.await(callbackType as Class<Any>, checkNotNull(args[3]), SEND_TIMEOUT_MS) { callback ->
            args[2] = request
            args[3] = callback
            method.invoke(engine, *args)
        }
    } catch (t: Throwable) {
        warnOnce("could not send another request", t)
        null
    }

    /** The code of a `KBusinessException`, Bilibili's own refusal. Null for a network or platform error. */
    private fun refusal(error: Any?): Int? =
        error?.javaClass?.methods?.firstOrNull { it.name == "getCode" && it.parameterCount == 0 && it.returnType == Int::class.java }?.invoke(error) as? Int

    private fun dumpReply(rpc: String, reply: ByteArray) {
        if (dump == null || !router.tracing) return
        try {
            dump(rpc, reply)
        } catch (t: Throwable) {
            warnOnce("could not dump a reply", t)
        }
    }

    /** `KDynamicMoss.Companion.getDynAllMethod()` is a descriptor whose RPC name we know. */
    private fun calibrate(classLoader: ClassLoader, descriptorType: Class<*>): RpcNameReader {
        try {
            val moss = Class.forName(CALIBRATION_CLASS, true, classLoader)
            val companion = moss.getField("Companion").get(null)
            val sample = checkNotNull(companion.javaClass.getMethod("getDynAllMethod").invoke(companion)) { "getDynAllMethod() returned null" }
            check(descriptorType.isInstance(sample)) { "calibration sample is ${sample.javaClass}, the hook sees $descriptorType" }
            return RpcNameReader.calibrate(sample, "bilibili.app.dynamic.v2", "Dynamic", "DynAll")
        } catch (t: Throwable) {
            val cause = (t as? java.lang.reflect.InvocationTargetException)?.targetException ?: t
            throw IllegalStateException("RPC name calibration failed: ${cause.message ?: cause.javaClass.simpleName}", cause)
        }
    }

    private companion object {
        const val SEND_TIMEOUT_MS = 10_000L
        const val ENGINE = "kntr.base.moss.ignet.impl.grpc.GrpcEngine"
        const val CALIBRATION_CLASS = "com.bapis.bilibili.app.dynamic.v2.KDynamicMoss"
    }
}
