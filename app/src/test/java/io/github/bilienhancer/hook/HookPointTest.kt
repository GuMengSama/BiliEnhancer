package io.github.bilienhancer.hook

import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.EventLog
import io.github.bilienhancer.core.EventSource
import io.github.bilienhancer.core.Location
import io.github.bilienhancer.core.Locations
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointReport
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.foundAt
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

    fun other(): String = "other"
}

private class Probe(xposed: XposedInterface, log: RecordingLogger) : HookPoint("probe", xposed, log) {
    var failure: Throwable? = null
    var intercepted = 0
    var interceptFails = false
    var found = 0
    var bound = ArrayList<Executable>()
    var bindFails: Throwable? = null

    override fun find(classLoader: ClassLoader): Executable {
        found++
        failure?.let { throw it }
        return Target::class.java.getMethod("run")
    }

    override fun bind(target: Executable, classLoader: ClassLoader) {
        bindFails?.let { throw it }
        bound.add(target)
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
    fun aRefusedHookReportsInstallFailureAndCanBeRetried() {
        xposed.refuseHooks = true
        point.scan(testLoader)
        assertEquals(PointStatus.InstallFailed("IllegalStateException: hook refused", Locator.NAME), point.status)
        assertEquals(listOf("point probe: install failed: IllegalStateException: hook refused"), log.errors)
        xposed.refuseHooks = false
        point.scan(testLoader)
        assertEquals(PointStatus.Installed(Locator.NAME), point.status)
        assertEquals(1, xposed.hooks.size)
    }

    @Test
    fun scanningAgainAfterTheClassAppearsInstallsExactlyOneHook() {
        point.failure = HookMissing("class a.B")
        point.scan(testLoader)
        assertEquals(PointStatus.NotFound("class a.B"), point.status)
        assertTrue(xposed.hooks.isEmpty())
        point.failure = null
        point.scan(testLoader)
        point.scan(testLoader)
        assertEquals(PointStatus.Installed(Locator.NAME), point.status)
        assertEquals(listOf(run), xposed.hooks.map { it.target })
        assertEquals(listOf("point probe: installed"), log.infos)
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
        assertEquals(PointReport("probe", PointStatus.Installed(Locator.NAME), 2), point.report())
    }

    private val target = "Lio/github/bilienhancer/hook/Target;->"
    private fun locations(location: Location?) = Locations("/host/base.apk", "/module/base.apk", if (location == null) emptyMap() else mapOf("probe" to location))
    private fun found(member: String) = foundAt("$target$member()Ljava/lang/String;")
    private val other: Method = Target::class.java.getMethod("other")

    @Test
    fun theNameIsTriedFirstAndTheLocationsAreNeverConsultedWhenItHits() {
        point.scan(testLoader, locations(found("other")))
        assertEquals(PointStatus.Installed(Locator.NAME), point.status)
        assertEquals(listOf(run), xposed.hooks.map { it.target })
        assertEquals(listOf("point probe: installed"), log.infos)
    }

    @Test
    fun aFingerprintInstalledPointIsHookedAndCountsItsCalls() {
        point.failure = HookMissing("class a.B")
        point.scan(testLoader, locations(found("other")))
        assertEquals("other", xposed.call(other, Target()))
        assertEquals(PointReport("probe", PointStatus.Installed(Locator.FINGERPRINT), 1), point.report())
    }

    @Test
    fun aMissedFingerprintAppendsItsReasonToTheNameReasonAndNoLocationLeavesTheNameReason() {
        point.failure = HookMissing("class a.B")
        point.scan(testLoader, locations(Location.Missed("2 matches: La/B;->x()V")))
        assertEquals(PointStatus.NotFound("class a.B; fingerprint: 2 matches: La/B;->x()V", scanned = true), point.status)
        point.scan(testLoader, locations(null))
        assertEquals(PointStatus.NotFound("class a.B"), point.status)
        point.scan(testLoader, null)
        assertEquals(PointStatus.NotFound("class a.B"), point.status)
        assertTrue(xposed.hooks.isEmpty())
        assertEquals(3, log.warns.size)
    }

    @Test
    fun aTargetTheScanFoundIsStillBoundAndABindThatRefusesItIsNotFound() {
        point.failure = HookMissing("class a.B")
        point.bindFails = HookMissing("callback is not an interface")
        point.scan(testLoader, locations(found("other")))
        assertEquals(PointStatus.NotFound("callback is not an interface", scanned = true), point.status)
        assertTrue(xposed.hooks.isEmpty())
    }

    @Test
    fun aFingerprintThatFindsAnotherMethodThanTheNameIsCaughtWhenTheRenameIsSimulated() {
        point.scan(testLoader, locations(found("other")), simulateRename = true)
        assertEquals(
            PointStatus.NotFound("fingerprint finds io.github.bilienhancer.hook.Target.other(), the name finds io.github.bilienhancer.hook.Target.run()"),
            point.status,
        )
        assertTrue(xposed.hooks.isEmpty())
        assertEquals(1, log.warns.size)
    }

    @Test
    fun eachStageThatFailsIsToldAndEndsWhenThePointIsInstalled() {
        val events = EventLog({ 0 })
        point.sink = events
        point.failure = HookMissing("class a.B")
        point.scan(testLoader)
        point.failure = null
        point.bindFails = IllegalStateException("no field")
        point.scan(testLoader)
        point.bindFails = null
        xposed.refuseHooks = true
        point.scan(testLoader)
        assertEquals(listOf(EventCode.POINT_NOT_FOUND, EventCode.BIND_FAILED, EventCode.HOOK_INSTALL_FAILED), events.records().map { it.code })
        assertEquals(listOf(null), events.records().map { it.recovered }.distinct())
        xposed.refuseHooks = false
        point.scan(testLoader)
        assertEquals(listOf(0L), events.records().map { it.recovered }.distinct())
        assertEquals(EventSource(point = "probe"), events.records().map { it.source }.distinct().single())
    }

    @Test
    fun anErrorOfTheHostsOwnMethodIsNoFailureOfTheModule() {
        val events = EventLog({ 0 })
        val failing = object : HookPoint("host", xposed, log) {
            override fun find(classLoader: ClassLoader) = Target::class.java.getMethod("run")
            override fun intercept(chain: XposedInterface.Chain): Any? = throw IllegalStateException("the host's")
        }
        failing.sink = events
        failing.scan(testLoader)
        runCatching { xposed.call(run, Target()) }
        assertEquals(emptyList<EventCode>(), events.records().map { it.code })
    }
}
