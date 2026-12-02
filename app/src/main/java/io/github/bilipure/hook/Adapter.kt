package io.github.bilipure.hook

import io.github.bilipure.core.AdapterKind
import io.github.bilipure.core.AdapterStatus
import io.github.bilipure.core.Logger
import io.github.bilipure.core.Router
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** The hook point is not in this host build. [what] names the missing piece. */
class HookMissing(val what: String) : Exception(what)

/**
 * One generic response entry point. [install] never throws: a failure becomes [status], so the other adapters
 * and the host carry on. Subclasses count every call that reaches their hook in [callCount].
 */
abstract class Adapter(
    val kind: AdapterKind,
    protected val xposed: XposedInterface,
    protected val router: Router,
    protected val log: Logger,
) {
    @Volatile var status: AdapterStatus = AdapterStatus.Missing("not installed")
        private set

    protected val callCount = AtomicLong()
    val calls: Long get() = callCount.get()

    private val warned = AtomicBoolean()

    fun install(classLoader: ClassLoader) {
        status = try {
            attach(classLoader)
            AdapterStatus.Installed
        } catch (e: HookMissing) {
            AdapterStatus.Missing(e.what)
        } catch (t: Throwable) {
            log.error("adapter ${kind.id} failed to install", t)
            AdapterStatus.Failed("${t.javaClass.simpleName}: ${t.message}")
        }
    }

    protected abstract fun attach(classLoader: ClassLoader)

    /** A failure inside a hooker is logged once per adapter, then the call carries on untouched. */
    protected fun warnOnce(what: String, error: Throwable) {
        if (warned.compareAndSet(false, true)) log.warn("adapter ${kind.id}: $what, passing the call through", error)
    }

    protected fun ClassLoader.load(name: String): Class<*> =
        try {
            Class.forName(name, false, this)
        } catch (_: ClassNotFoundException) {
            throw HookMissing("class $name")
        }

    protected fun Class<*>.publicMethod(name: String, vararg params: Class<*>): Method =
        try {
            getMethod(name, *params)
        } catch (_: NoSuchMethodException) {
            throw HookMissing("method ${this.name}.$name(${params.joinToString { it.simpleName }})")
        }
}
