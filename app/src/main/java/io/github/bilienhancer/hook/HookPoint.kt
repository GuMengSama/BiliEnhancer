package io.github.bilienhancer.hook

import io.github.bilienhancer.core.DexMethod
import io.github.bilienhancer.core.DiagnosticSink
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.EventSource
import io.github.bilienhancer.core.Location
import io.github.bilienhancer.core.Locations
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.PointReport
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.Thrown
import io.github.bilienhancer.core.isInstalled
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

abstract class HookPoint(val id: String, protected val xposed: XposedInterface, protected val log: Logger) {
    @Volatile var status: PointStatus = PointStatus.Pending
        private set

    private val callCount = AtomicLong()
    val calls: Long get() = callCount.get()

    private val warned = AtomicBoolean()

    /** Gets told what fails here. Set before the first [scan]. */
    @Volatile var sink: DiagnosticSink = DiagnosticSink.NONE

    private val source = EventSource(point = id)

    /** How many calls were let through because of an error, and whether the last one was. */
    private val passed = AtomicLong()
    @Volatile private var passing = false

    protected abstract fun find(classLoader: ClassLoader): Executable

    protected open fun bind(target: Executable, classLoader: ClassLoader) {}

    protected abstract fun intercept(chain: XposedInterface.Chain): Any?

    @Synchronized
    fun scan(classLoader: ClassLoader, locations: Locations? = null, simulateRename: Boolean = false) {
        if (status.isInstalled) return
        val located = locate(classLoader, locations, simulateRename) ?: return
        try {
            bind(located.target, classLoader)
        } catch (e: HookMissing) {
            notFound(e.what, null, located.by == Locator.FINGERPRINT, EventCode.BIND_FAILED)
            return
        } catch (t: Throwable) {
            notFound(describe(t), t, located.by == Locator.FINGERPRINT, EventCode.BIND_FAILED)
            return
        }
        try {
            xposed.hook(located.target).intercept { chain ->
                callCount.incrementAndGet()
                if (passing) watchRecovery(chain) else intercept(chain)
            }
        } catch (t: Throwable) {
            status = PointStatus.InstallFailed(describe(t), located.by)
            log.error("point $id: install failed: ${describe(t)}", t)
            sink.emit(EventCode.HOOK_INSTALL_FAILED, source, t)
            return
        }
        val again = status != PointStatus.Pending
        status = PointStatus.Installed(located.by)
        if (again) sink.recovered(id)
        log.info(
            if (located.by == Locator.NAME) "point $id: installed" else "point $id: installed by fingerprint, the name said: ${located.nameMiss}",
        )
    }

    fun report() = PointReport(id, status, calls)

    /** After an error of the module's own part: the first call it gets through without one ends the failure. */
    private fun watchRecovery(chain: XposedInterface.Chain): Any? {
        val before = passed.get()
        val result = intercept(chain)
        if (passed.get() == before) {
            passing = false
            sink.recovered(id)
        }
        return result
    }

    /** The module's own part of a call failed, which goes on without it. An error of the host's method is none. */
    protected fun warnOnce(what: String, error: Throwable) {
        passed.incrementAndGet()
        passing = true
        sink.emit(EventCode.ADAPTER_PASSTHROUGH, source, error)
        if (warned.compareAndSet(false, true)) log.warn("point $id: $what, passing the call through", error)
    }

    private class Located(val target: Executable, val by: Locator, val nameMiss: String? = null)

    private class Miss(val reason: String, val cause: Throwable?)

    private fun locate(classLoader: ClassLoader, locations: Locations?, simulateRename: Boolean): Located? {
        val miss = try {
            if (simulateRename) throw HookMissing(SIMULATED)
            return Located(find(classLoader), Locator.NAME)
        } catch (e: HookMissing) {
            Miss(e.what, null)
        } catch (t: Throwable) {
            Miss(describe(t), t)
        }
        return when (val location = locations?.points?.get(id)) {
            null -> notFound(miss)
            is Location.Missed -> notFound(miss, "fingerprint: ${location.reason}")
            is Location.Found -> byFingerprint(location.method, classLoader, miss, simulateRename)
        }
    }

    private fun byFingerprint(method: DexMethod, classLoader: ClassLoader, miss: Miss, simulateRename: Boolean): Located? {
        val target = try {
            classLoader.resolve(method)
        } catch (e: HookMissing) {
            return notFound(miss, "fingerprint: ${e.what}")
        } catch (t: Throwable) {
            return notFound(miss, "fingerprint: ${describe(t)}")
        }
        if (simulateRename) disagreementWithName(target, classLoader)?.let { return notFound(Miss(it, null)) }
        return Located(target, Locator.FINGERPRINT, miss.reason)
    }

    private fun disagreementWithName(fingerprinted: Executable, classLoader: ClassLoader): String? {
        val named = try {
            find(classLoader)
        } catch (_: Throwable) {
            return null
        }
        return if (named == fingerprinted) null else "fingerprint finds ${fingerprinted.show()}, the name finds ${named.show()}"
    }

    private fun notFound(miss: Miss, fingerprint: String? = null): Located? {
        notFound(if (fingerprint == null) miss.reason else "${miss.reason}; $fingerprint", miss.cause, scanned = fingerprint != null)
        return null
    }

    private fun notFound(reason: String, cause: Throwable?, scanned: Boolean, code: EventCode = EventCode.POINT_NOT_FOUND) {
        status = PointStatus.NotFound(reason, scanned)
        sink.emit(code, source, cause)
        log.warn("point $id: not found: $reason", cause)
    }

    private fun describe(t: Throwable) = Thrown.describe(t)

    companion object {
        const val SIMULATED = "simulated by the debug settings"
    }
}
