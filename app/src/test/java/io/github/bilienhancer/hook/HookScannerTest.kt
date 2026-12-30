package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Location
import io.github.bilienhancer.core.Locations
import io.github.bilienhancer.core.LocationsCodec
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.Timing
import io.github.bilienhancer.core.foundAt
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class Fake {
    fun a() {}
    fun b() {}
}

private class FakePoint(name: String, xposed: XposedInterface, log: RecordingLogger) : HookPoint(name, xposed, log) {
    var present = true
    var renamed = false

    override fun find(classLoader: ClassLoader): Executable {
        if (!present || renamed) throw HookMissing("class gone")
        return Fake::class.java.getMethod(id)
    }

    override fun intercept(chain: XposedInterface.Chain): Any? = chain.proceed()
}

class HookScannerTest {
    private val xposed = FakeXposed()
    private val log = RecordingLogger()
    private val a = FakePoint("a", xposed, log)
    private val b = FakePoint("b", xposed, log)
    private var simulatedRename = emptySet<String>()
    private var locationsText: String? = null
    private var wanted = setOf("a", "b")
    private val sent = ArrayList<String?>()
    private val snapshots = ArrayList<String>()
    private val tasks = ArrayList<Pair<Long, Runnable>>()
    private val scanner = HookScanner(listOf(a, b), testLoader, "/host/base.apk", { simulatedRename }, { locationsText }, { sent.add(it) }, { snapshots.add(it) }, { delay, task -> tasks.add(delay to task) }, { wanted })

    private fun runTasks() {
        while (tasks.isNotEmpty()) tasks.removeAt(0).second.run()
    }

    @Test
    fun startSendsNothingWhenNoOneAskedAndEveryPointIsInstalled() {
        scanner.start(null)
        assertTrue(tasks.isEmpty())
        assertTrue(sent.isEmpty())
    }

    @Test
    fun startSendsOnceAfterTheStartupDelayWhenARequestIsWaiting() {
        scanner.start("n1")
        assertEquals(listOf(HookScanner.STARTUP_DELAY_MS), tasks.map { it.first })
        assertTrue(sent.isEmpty())
        runTasks()
        scanner.onChange("n1")
        assertTrue(tasks.isEmpty())
        assertEquals(listOf("n1"), sent)
    }

    @Test
    fun aNewRequestRescansOffTheCallersThreadAndAnswersOnce() {
        b.present = false
        scanner.start(null)
        runTasks()
        sent.clear()
        b.present = true
        scanner.onChange("n2")
        assertEquals(listOf(0L), tasks.map { it.first })
        assertEquals(PointStatus.NotFound("class gone"), b.status)
        runTasks()
        assertEquals(PointStatus.Installed(Locator.NAME), b.status)
        assertEquals(listOf("n2"), sent)
    }

    private fun locations(apk: String = "/host/base.apk", vararg points: Pair<String, Location>) =
        LocationsCodec.encode(Locations(apk, "/module/base.apk", points.toMap()))

    private val fakeA = foundAt("Lio/github/bilienhancer/hook/Fake;->a()V")
    private val fakeB = foundAt("Lio/github/bilienhancer/hook/Fake;->b()V")

    @Test
    fun startInstallsARenamedPointFromTheLocationsOfThisHostApk() {
        a.renamed = true
        locationsText = locations(points = arrayOf("a" to fakeA))
        scanner.start(null)
        assertEquals(PointStatus.Installed(Locator.FINGERPRINT), a.status)
        assertEquals(PointStatus.Installed(Locator.NAME), b.status)
        assertTrue(tasks.isEmpty())
    }

    @Test
    fun theLocationsOfAnotherApkAreIgnoredAndMalformedTextToo() {
        a.renamed = true
        locationsText = locations("/other/base.apk", "a" to fakeA)
        scanner.start(null)
        assertEquals(PointStatus.NotFound("class gone"), a.status)
        locationsText = "garbage"
        scanner.onChange("n1")
        runTasks()
        assertEquals(PointStatus.NotFound("class gone"), a.status)
    }

    @Test
    fun newLocationsRescanTheMissingPointsOffTheCallersThreadAndReportWithoutAnAnswer() {
        a.renamed = true
        scanner.start(null)
        runTasks()
        sent.clear()
        locationsText = locations(points = arrayOf("a" to fakeA))
        scanner.onChange(null)
        assertEquals(listOf(0L), tasks.map { it.first })
        assertEquals(PointStatus.NotFound("class gone"), a.status)
        runTasks()
        assertEquals(PointStatus.Installed(Locator.FINGERPRINT), a.status)
        assertEquals(listOf<String?>(null), sent)
        assertEquals(2, xposed.hooks.size)
    }

    @Test
    fun theSameLocationsAgainOrLocationsWhenEveryPointIsInstalledDoNothing() {
        a.renamed = true
        scanner.start(null)
        runTasks()
        locationsText = locations(points = arrayOf("b" to fakeB))
        scanner.onChange(null)
        runTasks()
        sent.clear()
        scanner.onChange(null)
        assertTrue(tasks.isEmpty())
        locationsText = locations(points = arrayOf("a" to fakeA))
        scanner.onChange(null)
        runTasks()
        sent.clear()
        locationsText = locations(points = arrayOf("a" to fakeA, "b" to fakeB))
        scanner.onChange(null)
        assertTrue(tasks.isEmpty())
        assertTrue(sent.isEmpty())
    }

    @Test
    fun aPointNoFeatureWantsWaitsForTheEndOfStartupAndIsNotReported() {
        wanted = setOf("a")
        scanner.start(null)
        assertEquals(PointStatus.Installed(Locator.NAME), a.status)
        assertEquals(PointStatus.Pending, b.status)
        assertEquals(listOf(HookScanner.STARTUP_DELAY_MS), tasks.map { it.first })
        runTasks()
        assertEquals(PointStatus.Installed(Locator.NAME), b.status)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun aLatePointThatIsMissingIsReported() {
        wanted = setOf("a")
        b.present = false
        scanner.start(null)
        runTasks()
        assertEquals(PointStatus.NotFound("class gone"), b.status)
        assertEquals(listOf<String?>(null), sent)
    }

    @Test
    fun aFeatureSwitchedOnDuringStartupGetsItsPointAtOnce() {
        wanted = emptySet()
        scanner.start(null)
        val late = tasks.removeAt(0)
        scanner.onChange(null)
        assertTrue(tasks.isEmpty())
        wanted = setOf("b")
        scanner.onChange(null)
        assertEquals(listOf(0L), tasks.map { it.first })
        runTasks()
        assertEquals(PointStatus.Pending, a.status)
        assertEquals(PointStatus.Installed(Locator.NAME), b.status)
        late.second.run()
        assertEquals(PointStatus.Installed(Locator.NAME), a.status)
        assertEquals(2, xposed.hooks.size)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun aSimulatedRenameIsTriedAtStartEvenWhenNoFeatureWantsThePoint() {
        wanted = emptySet()
        simulatedRename = setOf("a")
        scanner.start(null)
        assertEquals(PointStatus.NotFound(HookPoint.SIMULATED), a.status)
        assertEquals(PointStatus.Pending, b.status)
    }

    @Test
    fun aSnapshotIsAnsweredOnceAndTouchesNothing() {
        b.present = false
        scanner.start(null)
        runTasks()
        sent.clear()
        b.present = true
        val timings = scanner.timings
        repeat(2) { scanner.onChange(null, "s1") }
        runTasks()
        assertEquals(listOf("s1"), snapshots)
        assertEquals("the point under investigation stays as it is", PointStatus.NotFound("class gone"), b.status)
        assertEquals(emptyList<String?>(), sent)
        assertEquals(timings, scanner.timings)
        scanner.onChange("n1", "s1")
        runTasks()
        assertEquals("asked for by hand", PointStatus.Installed(Locator.NAME), b.status)
        assertEquals(listOf("s1") to listOf<String?>("n1"), snapshots to sent)
    }

    @Test
    fun aSnapshotAskedForBeforeTheStartIsAnsweredAfterIt() {
        scanner.start(null, "s1")
        assertTrue(snapshots.isEmpty())
        runTasks()
        scanner.onChange(null, "s1")
        runTasks()
        assertEquals(listOf("s1"), snapshots)
        assertTrue("and no scan's report with it", sent.isEmpty())
    }

    @Test
    fun aSnapshotAnsweredBeforeTheLatePointsWereInIsAnsweredAgain() {
        wanted = setOf("a")
        scanner.start(null)
        val late = tasks.removeAt(0).second
        scanner.onChange(null, "s1")
        runTasks()
        assertEquals("answered at once, without b", listOf("s1") to PointStatus.Pending, snapshots.toList() to b.status)
        late.run()
        assertEquals(listOf("s1", "s1") to PointStatus.Installed(Locator.NAME), snapshots.toList() to b.status)
    }

    @Test
    fun eachKindOfScanSaysHowLongItTook() {
        wanted = setOf("a")
        scanner.start(null)
        runTasks()
        scanner.onChange("n1")
        runTasks()
        assertEquals(Timing.Pass.entries.toList(), scanner.timings.filter { it.point == null }.map { it.pass })
        assertTrue(scanner.timings.all { it.micros >= 0 })
    }
}
