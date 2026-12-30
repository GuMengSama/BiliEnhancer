package io.github.bilienhancer.app

import android.app.Application
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.ExitReason
import io.github.bilienhancer.core.Receipt
import io.github.bilienhancer.core.RunExit
import io.github.bilienhancer.core.Samples
import io.github.bilienhancer.core.Samples.STARTED
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBinder

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ReportStoreTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val provider = Robolectric.setupContentProvider(ReportProvider::class.java)

    @Before
    fun startOver() {
        restartReportStore()
        ShadowBinder.setCallingUid(HOST_UID)
        shadowOf(app.packageManager).setPackagesForUid(HOST_UID, Contract.HOST_PACKAGE)
    }

    private fun publish(report: Diagnostics, method: String = Contract.METHOD_PUBLISH): Receipt = publish(DiagnosticsCodec.encode(report), report.origin?.report, method)

    private fun publish(lines: List<String>, id: String?, method: String = Contract.METHOD_PUBLISH): Receipt {
        val reply = provider.call(method, null, Bundle().apply {
            putStringArrayList(Contract.EXTRA_LINES, ArrayList(lines))
            putString(Contract.EXTRA_REPORT_ID, id)
        })
        return Receipt.of(id, reply?.getString(Contract.EXTRA_REPORT_ID), reply?.getString(Contract.EXTRA_OUTCOME))
    }

    private fun later(run: String, after: Long = 100_000) = Samples.normal(run).copy(started = STARTED + after)

    @Test
    fun storedIsSaidOnlyOfWhatAnotherProcessWouldFind() {
        assertEquals(Receipt.STORED, publish(Samples.normal()))
        restartReportStore()
        assertEquals("RUNAAA", ReportStore.read(app)!!.diagnostics.origin!!.run)

        // A folder in its place, so that the file cannot be replaced.
        val file = File(app.filesDir, "report.txt")
        file.delete()
        File(file, "x").mkdirs()
        assertEquals(Receipt.MEMORY_ONLY, publish(Samples.normal(seq = 2)))
        assertEquals("shown all the same", 2L, ReportStore.read(app)!!.diagnostics.origin!!.seq)
        file.deleteRecursively()
        assertEquals("the same one again is written now", Receipt.STORED, publish(Samples.normal(seq = 2)))
    }

    @Test
    fun aLateReportNeverReplacesANewerOne() {
        assertEquals(Receipt.STORED, publish(Samples.normal(seq = 3)))
        assertEquals(Receipt.REJECTED, publish(Samples.normal(seq = 2)))
        assertEquals(Receipt.STORED, publish(Samples.normal(seq = 3)))
        assertEquals(3L, ReportStore.read(app)!!.diagnostics.origin!!.seq)

        assertEquals(Receipt.STORED, publish(later("RUNBBB")))
        assertEquals("an earlier run goes to the past", Receipt.STORED, publish(Samples.normal(seq = 4)))
        assertEquals("RUNBBB", ReportStore.read(app)!!.diagnostics.origin!!.run)
        assertEquals(listOf("RUNAAA" to 4L), ReportStore.snapshot(app).second.map { it.diagnostics.origin!!.let { origin -> origin.run to origin.seq } })
    }

    @Test
    fun strangersAndNonsenseGetNoStoredReport() {
        assertEquals("the sender learns that it is of no use", Receipt.REJECTED, publish(listOf("hello"), "RPTAAA"))
        ShadowBinder.setCallingUid(HOST_UID + 1)
        assertEquals(Receipt.UNCONFIRMED, publish(Samples.normal()))
        assertNull(ReportStore.read(app))
    }

    @Test
    fun aReportOfAnOldModuleIsTakenAndItsReceiptConfirmsNothing() {
        assertEquals(Receipt.UNCONFIRMED, publish(Samples.OLD_LINES, null))
        assertNotNull(ReportStore.read(app))
    }

    @Test
    fun aHealthyRunDoesNotCoverUpTheOneThatCrashed() {
        val crash = RunExit.Known(ExitReason.CRASH, System.currentTimeMillis())
        publish(Samples.ruleThrew())
        publish(later("RUNBBB"))
        publish(Samples.ruleThrew().copy(exit = crash), Contract.METHOD_PUBLISH_PAST)
        publish(later("RUNCCC", 200_000))
        publish(later("RUNDDD", 300_000))
        restartReportStore()
        val past = ReportStore.snapshot(app).second
        assertEquals("the last one and the last with a fault", listOf("RUNCCC", "RUNAAA"), past.map { it.diagnostics.origin!!.run })
        assertEquals("both reports of the run made one", crash, past.last().diagnostics.exit)
    }

    @Test
    fun historyAlsoExpiresWhileTheAppStaysOpen() {
        val now = System.currentTimeMillis()
        ReportStore.putPast(app, Samples.normal(), now)
        assertEquals(1, ReportStore.snapshot(app, now).second.size)
        assertEquals(0, ReportStore.snapshot(app, now + 48 * 3_600_000L).second.size)
        assertEquals(0, File(app.filesDir, "runs").list()!!.size)
    }

    @Test
    fun whatIsTwoDaysOldIsGone() {
        ReportStore.putPast(app, Samples.normal(), System.currentTimeMillis() - 49 * 3_600_000L)
        assertEquals(emptyList<StoredReport>(), ReportStore.snapshot(app).second)
        assertEquals(0, File(app.filesDir, "runs").list()!!.size)
    }

    private companion object {
        const val HOST_UID = 10_123
    }
}
