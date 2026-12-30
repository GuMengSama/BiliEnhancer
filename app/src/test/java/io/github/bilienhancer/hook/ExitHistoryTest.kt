package io.github.bilienhancer.hook

import android.app.ApplicationExitInfo
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.ExitReason
import io.github.bilienhancer.core.ExitRecord
import io.github.bilienhancer.core.RunExit
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ExitHistoryTest {
    private fun past(pid: Int? = 7, started: Long? = 1_000, next: Long? = 5_000) =
        FaultFile.Past(File("x"), pid, next, Diagnostics("bili", null, null, "", null, emptyList(), emptyList(), started = started))

    private fun read(vararg records: ExitRecord) = ExitHistory.Records.Read(records.toList())

    @Test
    fun aRunEndsAsItsOwnRecordSaysAndIsUnknownOtherwise() {
        val anr = ExitRecord("bili", 7, 4_000, ExitReason.ANR)
        assertEquals(RunExit.Known(ExitReason.ANR, 4_000), ExitHistory.of(past(), read(anr), now = 9_000))
        assertEquals("a process that has not started again", RunExit.Known(ExitReason.ANR, 8_000), ExitHistory.of(past(next = null), read(anr.copy(at = 8_000)), now = 9_000))
        val none = RunExit.Unknown(RunExit.Why.NONE)
        assertEquals(listOf(none, none), listOf(past(pid = null), past(started = null)).map { ExitHistory.of(it, read(anr), 9_000) })
        assertEquals(RunExit.Unknown(RunExit.Why.UNSUPPORTED), ExitHistory.of(past(), ExitHistory.Records.None(RunExit.Why.UNSUPPORTED), 9_000))
    }

    @Test
    fun anUnclearSignalIsNoCrash() {
        assertEquals(listOf(ExitReason.CRASH_NATIVE, ExitReason.SIGNALED, ExitReason.USER_REQUESTED, ExitReason.UNKNOWN), listOf(ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_SIGNALED, ApplicationExitInfo.REASON_USER_REQUESTED, 99).map(ExitHistory::reasonOf))
        assertEquals(setOf(ExitReason.CRASH, ExitReason.CRASH_NATIVE, ExitReason.ANR, ExitReason.INITIALIZATION_FAILURE), ExitReason.entries.filter { it.isCrash }.toSet())
    }

    @Test
    @Config(sdk = [29])
    fun androidTenHasNoHistory() {
        val records = ExitHistory.read(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        assertEquals(RunExit.Why.UNSUPPORTED, (records as ExitHistory.Records.None).why)
    }
}
