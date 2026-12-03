package io.github.bilipure.hook

import io.github.bilipure.core.AdapterKind
import io.github.bilipure.core.CallbackProxy
import io.github.bilipure.core.Logger
import io.github.bilipure.core.Router
import io.github.bilipure.core.RpcNameReader
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Hooks `GrpcEngine`'s one unary entry `a(aiz0, bhz0, byte[], bnt0, qhz0)`, which both the Java and the KMP
 * Moss stacks reach. The callback `bnt0` is wrapped so `onNext(byte[])` sees the reply bytes. `qhz0 != null`
 * means the call is gRPC-over-REST and the bytes are JSON, so those calls are only traced. The engine retries by
 * calling the same method again with the same callback, which by then is already wrapped.
 * While trace is on, [dump] gets each gRPC reply's raw bytes before any rule edits them.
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
            rewriteCallback(chain.args)
        } catch (t: Throwable) {
            warnOnce("could not wrap the callback", t)
            null
        }
        return if (args == null) chain.proceed() else chain.proceed(args)
    }

    /** Returns the arguments with the callback wrapped, or null to leave the call alone. */
    private fun rewriteCallback(args: List<Any?>): Array<Any?>? {
        val request = args[2] as? ByteArray ?: return null
        val rpc = names.read(args[1] ?: return null)
        if (args[4] != null) {
            router.trace(AdapterKind.MOSS, rpc, "REST", request.size, "req")
            return null
        }
        router.trace(AdapterKind.MOSS, rpc, "gRPC", request.size, "req")
        val callback = args[3] ?: return null
        if (CallbackProxy.isWrapped(callback) || !router.mossWanted(rpc)) return null
        @Suppress("UNCHECKED_CAST")
        val wrapped = CallbackProxy.wrapOnNext(callbackType as Class<Any>, callback) { reply ->
            router.trace(AdapterKind.MOSS, rpc, "gRPC", reply.size, "resp")
            dumpReply(rpc, reply)
            router.applyMoss(rpc, reply)
        }
        return args.toTypedArray().also { it[3] = wrapped }
    }

    // A throw here would make the callback proxy forward the reply with no rule applied.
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
        const val ENGINE = "kntr.base.moss.ignet.impl.grpc.GrpcEngine"
        const val CALIBRATION_CLASS = "com.bapis.bilibili.app.dynamic.v2.KDynamicMoss"
    }
}
