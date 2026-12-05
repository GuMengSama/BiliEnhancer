package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Location
import io.github.bilienhancer.core.Locations
import io.github.bilienhancer.core.LocationsCodec
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.RecordingLogger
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
    private val sent = ArrayList<String?>()
    private val tasks = ArrayList<Pair<Long, Runnable>>()
    private val scanner = HookScanner(listOf(a, b), testLoader, "/host/base.apk", { simulatedRename }, { locationsText }, { sent.add(it) }, { delay, task -> tasks.add(delay to task) })

    private fun runTasks() {
        while (tasks.isNotEmpty()) tasks.removeAt(0).second.run()
    }

    @Test
    fun startScansEveryPointOnTheCallersThread() {
        scanner.start(null)
        assertEquals(listOf(PointStatus.Installed(Locator.NAME), PointStatus.Installed(Locator.NAME)), listOf(a, b).map { it.status })
        assertEquals(2, xposed.hooks.size)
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
        assertEquals(listOf("n1"), sent)
    }

    @Test
    fun startSendsAnUnansweredReportWhenAPointIsNotInstalled() {
        b.present = false
        scanner.start(null)
        assertEquals(listOf(HookScanner.STARTUP_DELAY_MS), tasks.map { it.first })
        runTasks()
        assertEquals(listOf<String?>(null), sent)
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

    @Test
    fun theSameRequestAgainDoesNothing() {
        scanner.start(null)
        scanner.onChange("n2")
        runTasks()
        scanner.onChange("n2")
        assertTrue(tasks.isEmpty())
        assertEquals(listOf("n2"), sent)
    }

    @Test
    fun theRequestStartupAnsweredIsNotAnsweredAgain() {
        scanner.start("n1")
        runTasks()
        scanner.onChange("n1")
        assertTrue(tasks.isEmpty())
        assertEquals(listOf("n1"), sent)
    }

    @Test
    fun noRequestDoesNothingAndDoesNotForgetTheLastOne() {
        scanner.start(null)
        scanner.onChange("n2")
        runTasks()
        scanner.onChange(null)
        scanner.onChange("n2")
        assertTrue(tasks.isEmpty())
        assertEquals(listOf("n2"), sent)
        scanner.onChange("n3")
        runTasks()
        assertEquals(listOf("n2", "n3"), sent)
    }

    @Test
    fun theDebugFaultsAreScannedAsNotFoundAndDroppedByTheNextRequest() {
        simulatedRename = setOf("a")
        scanner.start(null)
        assertEquals(PointStatus.NotFound("simulated by the debug settings"), a.status)
        assertEquals(PointStatus.Installed(Locator.NAME), b.status)
        runTasks()
        simulatedRename = emptySet()
        scanner.onChange("n2")
        runTasks()
        assertEquals(PointStatus.Installed(Locator.NAME), a.status)
        assertEquals(listOf(null, "n2"), sent)
        assertEquals(2, xposed.hooks.size)
    }

    @Test
    fun aFaultOnAPointThatIsAlreadyInstalledChangesNothing() {
        scanner.start(null)
        simulatedRename = setOf("a")
        scanner.onChange("n2")
        runTasks()
        assertEquals(PointStatus.Installed(Locator.NAME), a.status)
        assertEquals(2, xposed.hooks.size)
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
    fun aStoredDescriptorThatDoesNotParseReachesThePointAsAMissedFingerprint() {
        a.renamed = true
        locationsText = "${LocationsCodec.HEADER}\napk\t/host/base.apk\nmodule\t/module/base.apk\nfound\ta\tnot a descriptor"
        scanner.start(null)
        assertEquals(PointStatus.NotFound("class gone; fingerprint: malformed descriptor not a descriptor"), a.status)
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
    fun theDebugRenameTakesTheFingerprintOfAPointWhoseNameIsStillThere() {
        simulatedRename = setOf("a")
        locationsText = locations(points = arrayOf("a" to fakeA))
        scanner.start(null)
        assertEquals(PointStatus.Installed(Locator.FINGERPRINT), a.status)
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
    fun aRequestAndNewLocationsInOneChangeAreOneRescanThatAnswersTheRequest() {
        a.renamed = true
        scanner.start(null)
        runTasks()
        sent.clear()
        locationsText = locations(points = arrayOf("a" to fakeA))
        scanner.onChange("n2")
        assertEquals(1, tasks.size)
        runTasks()
        assertEquals(listOf<String?>("n2"), sent)
        assertEquals(PointStatus.Installed(Locator.FINGERPRINT), a.status)
    }

    @Test
    fun locationsThatDoNotHelpStillGetOneReportBecauseSomethingChanged() {
        a.renamed = true
        scanner.start(null)
        runTasks()
        sent.clear()
        locationsText = locations(points = arrayOf("a" to Location.Missed("0 matches")))
        scanner.onChange(null)
        runTasks()
        assertEquals(PointStatus.NotFound("class gone; fingerprint: 0 matches"), a.status)
        assertEquals(listOf<String?>(null), sent)
    }
}
