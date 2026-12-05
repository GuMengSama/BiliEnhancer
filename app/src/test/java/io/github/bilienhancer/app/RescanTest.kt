package io.github.bilienhancer.app

import io.github.bilienhancer.core.Diagnostics
import org.junit.Assert.assertEquals
import org.junit.Test

class RescanTest {
    private fun answering(nonce: String) = StoredReport(Diagnostics("", null, null, "", nonce, emptyList(), emptyList()), 1)

    @Test
    fun aReportThatEchoesTheNonceEndsTheWaitAndTheNoAnswer() {
        assertEquals(Rescan.Idle, Rescan.Waiting("n").answeredBy(answering("n")))
        assertEquals(Rescan.Idle, Rescan.NoAnswer("n").answeredBy(answering("n")))
    }

    @Test
    fun aReportThatAnswersSomethingElseChangesNothing() {
        assertEquals(Rescan.Waiting("n"), Rescan.Waiting("n").answeredBy(answering("old")))
        assertEquals(Rescan.Waiting("n"), Rescan.Waiting("n").answeredBy(answering("")))
        assertEquals(Rescan.NoAnswer("n"), Rescan.NoAnswer("n").answeredBy(answering("old")))
    }

    @Test
    fun noReportYetChangesNothing() {
        assertEquals(Rescan.Waiting("n"), Rescan.Waiting("n").answeredBy(null))
        assertEquals(Rescan.Idle, Rescan.Idle.answeredBy(answering("n")))
    }

    @Test
    fun aWaitThatTimesOutBecomesNoAnswerForTheSameRequestAndNothingElseMoves() {
        assertEquals(Rescan.NoAnswer("n"), Rescan.Waiting("n").timedOut())
        assertEquals(Rescan.Idle, Rescan.Idle.timedOut())
        assertEquals(Rescan.NoAnswer("n"), Rescan.NoAnswer("n").timedOut())
    }

    @Test
    fun aLateReportStillEndsTheNoAnswer() {
        assertEquals(Rescan.Idle, Rescan.Waiting("n").timedOut().answeredBy(answering("n")))
    }
}
