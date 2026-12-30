package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.Receipt
import io.github.bilienhancer.core.RecordingLogger
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StartFailureTest {
    private val dir: File = Files.createTempDirectory("start").toFile()
    private val sent = ArrayList<Diagnostics>()

    private fun file(process: String, pid: Int = 1) = FaultFile(dir, process, RecordingLogger(), pid) { _, _ -> true }

    private fun failure(process: String, answers: List<Receipt>) =
        StartFailure(process, "RUNRUN", "/data/app/x/base.apk", file(process), { "9.25.0 (9250300)" }, { _, lines -> sent.add(DiagnosticsCodec.decode(lines)!!); answers[sent.size - 1] }, started = 10, wait = {})

    @Test
    fun theMainProcessTriesUntilTheModuleAppHasStoredTheReport() {
        failure(Contract.HOST_PACKAGE, listOf(Receipt.UNCONFIRMED, Receipt.MEMORY_ONLY, Receipt.STORED)).tell(IllegalStateException("boom"))
        assertEquals(3, sent.size)
        assertEquals("it is the same report each time", 1, sent.map { it.origin }.distinct().size)
        val report = sent.last()
        assertEquals(listOf("IllegalStateException: boom"), report.failedStarts.map { it.error })
        assertTrue(report.failedStarts.single().frames.first(), "StartFailureTest" in report.failedStarts.single().frames.first())
        assertEquals("9.25.0 (9250300)", report.host)
        val next = file(Contract.HOST_PACKAGE, 2).apply { rotate(99) }
        assertEquals("the next run still has it", report.thrown, next.past(since = 99).single().report.thrown)
    }

    @Test
    fun aSubprocessLeavesItForTheMainProcess() {
        failure(Contract.WEB_PROCESS, emptyList()).tell(IllegalStateException("boom"))
        assertEquals(emptyList<Diagnostics>(), sent)
        val told = file(Contract.HOST_PACKAGE).others(since = 0).single()
        assertEquals(Contract.WEB_PROCESS to listOf("IllegalStateException: boom"), told.process to told.thrown.map { it.error })
    }

    @Test
    fun itGivesUpOnAModuleAppThatNeverAnswers() {
        failure(Contract.HOST_PACKAGE, List(9) { Receipt.UNCONFIRMED }).tell(IllegalStateException("boom"))
        assertEquals(3, sent.size)
    }

    @Test
    fun aReportThatIsRefusedIsNotSentAgain() {
        failure(Contract.HOST_PACKAGE, List(9) { Receipt.REJECTED }).tell(IllegalStateException("boom"))
        assertEquals(1, sent.size)
    }
}
