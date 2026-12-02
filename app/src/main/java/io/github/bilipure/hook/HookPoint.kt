package io.github.bilipure.hook

import io.github.bilipure.core.Logger
import io.github.bilipure.core.PointReport
import io.github.bilipure.core.PointStatus
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * One place BiliPure hooks the host. [scan] locates the target, then hooks it, and records how far it got in [status].
 * It never throws, and an installed point is never hooked twice, so scanning again retries only what is not installed.
 * A point that is not installed always leaves a warning or an error in the log. Every call that reaches the hook is
 * counted in [calls] before [intercept] runs.
 */
abstract class HookPoint(val id: String, protected val xposed: XposedInterface, protected val log: Logger) {
    @Volatile var status: PointStatus = PointStatus.Pending
        private set

    private val callCount = AtomicLong()
    val calls: Long get() = callCount.get()

    private val warned = AtomicBoolean()

    /** Finds the method to hook and keeps what [intercept] needs from the host build. Throws [HookMissing] when the build has no such target. */
    protected abstract fun locate(classLoader: ClassLoader): Executable

    protected abstract fun intercept(chain: XposedInterface.Chain): Any?

    /** [simulateNotFound] skips the host and reports the point as not found, so debug builds can show that case. */
    @Synchronized
    fun scan(classLoader: ClassLoader, simulateNotFound: Boolean = false) {
        if (status == PointStatus.Installed) return
        val target = try {
            if (simulateNotFound) throw HookMissing(SIMULATED)
            locate(classLoader)
        } catch (e: HookMissing) {
            notFound(e.what, null)
            return
        } catch (t: Throwable) {
            notFound(describe(t), t)
            return
        }
        try {
            xposed.hook(target).intercept { chain ->
                callCount.incrementAndGet()
                intercept(chain)
            }
        } catch (t: Throwable) {
            status = PointStatus.InstallFailed(describe(t))
            log.error("point $id: install failed: ${describe(t)}", t)
            return
        }
        status = PointStatus.Installed
        log.info("point $id: installed")
    }

    fun report() = PointReport(id, status, calls)

    /** A failure inside a hooker is logged once per point, then the call carries on untouched. */
    protected fun warnOnce(what: String, error: Throwable) {
        if (warned.compareAndSet(false, true)) log.warn("point $id: $what, passing the call through", error)
    }

    private fun notFound(reason: String, cause: Throwable?) {
        status = PointStatus.NotFound(reason)
        log.warn("point $id: not found: $reason", cause)
    }

    private fun describe(t: Throwable) = "${t.javaClass.simpleName}: ${t.message}"

    companion object {
        const val SIMULATED = "simulated by the debug settings"
    }
}
