package io.github.bilipure.hook

import io.github.bilipure.core.PointReport
import io.github.bilipure.core.PointStatus
import io.github.bilipure.core.RecordingLogger
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Method
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class Target {
    var ran = 0

    fun run(): String {
        ran++
        return "ran"
    }
}

/** Locates [Target.run] unless told otherwise. [failure] is thrown by [locate] while set. */
private class Probe(xposed: XposedInterface, log: RecordingLogger) : HookPoint("probe", xposed, log) {
    var failure: Throwable? = null
    var intercepted = 0
    var interceptFails = false

    override fun locate(classLoader: ClassLoader): Executable {
        failure?.let { throw it }
        return Target::class.java.getMethod("run")
    }

    override fun intercept(chain: XposedInterface.Chain): Any? {
        intercepted++
        check(!interceptFails) { "hooker failed" }
        return chain.proceed()
    }
}

class HookPointTest {
    private val xposed = FakeXposed()
    private val log = RecordingLogger()
    private val point = Probe(xposed, log)
    private val run: Method = Target::class.java.getMethod("run")

    @Test
    fun aNewPointIsPendingWithNoCalls() {
        assertEquals(PointStatus.Pending, point.status)
        assertEquals(PointReport("probe", PointStatus.Pending, 0), point.report())
        assertTrue(xposed.hooks.isEmpty())
    }

    @Test
    fun aTargetThatIsNotThereIsNotFoundWithItsReasonAndOneWarning() {
        point.failure = HookMissing("class a.B")
        point.scan(testLoader)
        assertEquals(PointStatus.NotFound("class a.B"), point.status)
        assertEquals(listOf("point probe: not found: class a.B"), log.warns)
        assertTrue(xposed.hooks.isEmpty())
    }

    @Test
    fun anyOtherFailureWhileLocatingIsNotFoundWithItsTypeAndMessageAndTheTrace() {
        val boom = IllegalStateException("two candidates")
        point.failure = boom
        point.scan(testLoader)
        assertEquals(PointStatus.NotFound("IllegalStateException: two candidates"), point.status)
        assertEquals(listOf("point probe: not found: IllegalStateException: two candidates"), log.warns)
        assertEquals(listOf<Throwable>(boom), log.throwables)
    }

    @Test
    fun aHookTheFrameworkRefusesIsInstallFailedAndLoggedAsAnError() {
        xposed.refuseHooks = true
        point.scan(testLoader)
        assertEquals(PointStatus.InstallFailed("IllegalStateException: hook refused"), point.status)
        assertEquals(listOf("point probe: install failed: IllegalStateException: hook refused"), log.errors)
    }

    @Test
    fun aRefusedHookIsHookedOnTheNextScanOnceTheFrameworkAcceptsIt() {
        xposed.refuseHooks = true
        point.scan(testLoader)
        xposed.refuseHooks = false
        point.scan(testLoader)
        assertEquals(PointStatus.Installed, point.status)
        assertEquals(1, xposed.hooks.size)
    }

    @Test
    fun scanningAgainAfterTheClassAppearsInstallsExactlyOneHook() {
        point.failure = HookMissing("class a.B")
        point.scan(testLoader)
        point.scan(testLoader)
        assertTrue(xposed.hooks.isEmpty())
        point.failure = null
        point.scan(testLoader)
        assertEquals(PointStatus.Installed, point.status)
        assertEquals(listOf(run), xposed.hooks.map { it.target })
        assertEquals(listOf("point probe: installed"), log.infos)
    }

    @Test
    fun scanningAnInstalledPointAgainHooksOnceAndLocatesNothing() {
        point.scan(testLoader)
        point.failure = HookMissing("class a.B")
        point.scan(testLoader)
        point.scan(testLoader, simulateNotFound = true)
        assertEquals(PointStatus.Installed, point.status)
        assertEquals(1, xposed.hooks.size)
        assertTrue(log.warns.isEmpty())
    }

    @Test
    fun aSimulatedNotFoundHooksNothingAndLeavesAWarning() {
        point.scan(testLoader, simulateNotFound = true)
        assertEquals(PointStatus.NotFound("simulated by the debug settings"), point.status)
        assertTrue(xposed.hooks.isEmpty())
        assertEquals(listOf("point probe: not found: simulated by the debug settings"), log.warns)
    }

    @Test
    fun aPlainScanAfterASimulatedNotFoundInstallsThePoint() {
        point.scan(testLoader, simulateNotFound = true)
        point.scan(testLoader)
        assertEquals(PointStatus.Installed, point.status)
        assertEquals(1, xposed.hooks.size)
    }

    @Test
    fun everyCallThatReachesTheHookIsCountedEvenWhenTheHookerThrows() {
        point.scan(testLoader)
        val target = Target()
        assertEquals("ran", xposed.call(run, target))
        point.interceptFails = true
        try {
            xposed.call(run, target)
        } catch (_: IllegalStateException) {
        }
        assertEquals(2, point.calls)
        assertEquals(2, point.intercepted)
        assertEquals(PointReport("probe", PointStatus.Installed, 2), point.report())
    }

    @Test
    fun aPointThatIsNotInstalledAlwaysLeavesAWarningOrAnError() {
        point.failure = HookMissing("x")
        point.scan(testLoader)
        xposed.refuseHooks = true
        point.failure = null
        point.scan(testLoader)
        assertEquals(1, log.warns.size)
        assertEquals(1, log.errors.size)
    }
}
