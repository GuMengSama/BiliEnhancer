package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OriginTest {
    @Test
    fun onlyAReplyAboutTheSameReportSaysWhatBecameOfIt() {
        assertEquals(Receipt.STORED, Receipt.of("R1", "R1", "stored"))
        assertEquals(Receipt.MEMORY_ONLY, Receipt.of("R1", "R1", "memory_only"))
        assertEquals(Receipt.REJECTED, Receipt.of("R1", "R1", "rejected"))
        for ((id, outcome) in listOf(null to null, "R2" to "stored", "R1" to "", "R1" to "later", "R1" to null)) {
            assertEquals("$id $outcome", Receipt.UNCONFIRMED, Receipt.of("R1", id, outcome))
        }
    }

    @Test
    fun anIdIsNothingElse() {
        val id = Ids.next()
        assertEquals(id, Ids.parse(id))
        for (bad in listOf(null, "", "ABC", "abcd", "ABCD\t", "A".repeat(37))) assertNull(bad, Ids.parse(bad))
    }

    private fun exit(vararg records: ExitRecord) = RunExit.match("host", 7, 1_000, 5_000, records.toList())

    @Test
    fun anExitCountsOnlyWhenItCanBeNoOtherRuns() {
        val anr = ExitRecord("host", 7, 4_000, ExitReason.ANR)
        assertEquals(RunExit.Known(ExitReason.ANR, 4_000), exit(anr, anr.copy(process = "host:web"), anr.copy(pid = 8)))
        assertEquals("the pid had another owner before", RunExit.Unknown(RunExit.Why.NONE), exit(anr.copy(at = 900)))
        assertEquals("and after", RunExit.Unknown(RunExit.Why.NONE), exit(anr.copy(at = 9_000)))
        assertEquals(RunExit.Unknown(RunExit.Why.AMBIGUOUS), exit(anr, anr.copy(at = 4_500, reason = ExitReason.CRASH)))
        assertEquals(RunExit.Unknown(RunExit.Why.NONE), exit())
    }
}
