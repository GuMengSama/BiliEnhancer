package io.github.bilipure.hook

import io.github.bilipure.core.PointStatus
import io.github.bilipure.core.RecordingLogger
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class Fake {
    fun a() {}
    fun b() {}
}

/** Locates one method of [Fake], or reports it missing while [present] is false. */
private class FakePoint(name: String, xposed: XposedInterface, log: RecordingLogger) : HookPoint(name, xposed, log) {
    var present = true

    override fun locate(classLoader: ClassLoader): Executable {
        if (!present) throw HookMissing("class gone")
        return Fake::class.java.getMethod(id)
    }

    override fun intercept(chain: XposedInterface.Chain): Any? = chain.proceed()
}

class HookScannerTest {
    private val xposed = FakeXposed()
    private val log = RecordingLogger()
    private val a = FakePoint("a", xposed, log)
    private val b = FakePoint("b", xposed, log)
    private var faults = emptySet<String>()
    private val sent = ArrayList<String>()
    private val tasks = ArrayList<Pair<Long, Runnable>>()
    private val scanner = HookScanner(listOf(a, b), testLoader, { faults }, { sent.add(it) }, { delay, task -> tasks.add(delay to task) })

    private fun runTasks() {
        while (tasks.isNotEmpty()) tasks.removeAt(0).second.run()
    }

    @Test
    fun startScansEveryPointOnTheCallersThread() {
        scanner.start(null)
        assertEquals(listOf(PointStatus.Installed, PointStatus.Installed), listOf(a, b).map { it.status })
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
        assertEquals(listOf(""), sent)
    }

    @Test
    fun aNewRequestRescansOffTheCallersThreadAndAnswersOnce() {
        b.present = false
        scanner.start(null)
        runTasks()
        sent.clear()
        b.present = true
        scanner.onRequest("n2")
        assertEquals(listOf(0L), tasks.map { it.first })
        assertEquals(PointStatus.NotFound("class gone"), b.status)
        runTasks()
        assertEquals(PointStatus.Installed, b.status)
        assertEquals(listOf("n2"), sent)
    }

    @Test
    fun theSameRequestAgainDoesNothing() {
        scanner.start(null)
        scanner.onRequest("n2")
        runTasks()
        scanner.onRequest("n2")
        assertTrue(tasks.isEmpty())
        assertEquals(listOf("n2"), sent)
    }

    @Test
    fun theRequestStartupAnsweredIsNotAnsweredAgain() {
        scanner.start("n1")
        runTasks()
        scanner.onRequest("n1")
        assertTrue(tasks.isEmpty())
        assertEquals(listOf("n1"), sent)
    }

    @Test
    fun noRequestDoesNothingAndDoesNotForgetTheLastOne() {
        scanner.start(null)
        scanner.onRequest("n2")
        runTasks()
        scanner.onRequest(null)
        scanner.onRequest("n2")
        assertTrue(tasks.isEmpty())
        assertEquals(listOf("n2"), sent)
        scanner.onRequest("n3")
        runTasks()
        assertEquals(listOf("n2", "n3"), sent)
    }

    @Test
    fun theDebugFaultsAreScannedAsNotFoundAndDroppedByTheNextRequest() {
        faults = setOf("a")
        scanner.start(null)
        assertEquals(PointStatus.NotFound("simulated by the debug settings"), a.status)
        assertEquals(PointStatus.Installed, b.status)
        runTasks()
        faults = emptySet()
        scanner.onRequest("n2")
        runTasks()
        assertEquals(PointStatus.Installed, a.status)
        assertEquals(listOf("", "n2"), sent)
        assertEquals(2, xposed.hooks.size)
    }

    @Test
    fun aFaultOnAPointThatIsAlreadyInstalledChangesNothing() {
        scanner.start(null)
        faults = setOf("a")
        scanner.onRequest("n2")
        runTasks()
        assertEquals(PointStatus.Installed, a.status)
        assertEquals(2, xposed.hooks.size)
    }
}
