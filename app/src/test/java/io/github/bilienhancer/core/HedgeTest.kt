package io.github.bilienhancer.core

import io.github.bilienhancer.core.HedgeAction.Done
import io.github.bilienhancer.core.HedgeAction.Fail
import io.github.bilienhancer.core.HedgeAction.Launch
import io.github.bilienhancer.core.HedgeAction.Wait
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class HedgeTest {
    private val a = "https://a"
    private val b = "https://b"
    private val c = "https://c"
    private val found = Reply.Found("""[{"videoID":"x"}]""")
    private val failed = Reply.Failed(IOException("down"))

    private fun hedge() = Hedge(listOf(a, b, c))

    @Test
    fun unrelatedVideoOrPageWaitsForARequestedPageWithMarks() {
        val page = VideoPage(aid = 1, cid = 10)
        val collision = """{"videoID":"collision","segments":[{"category":"sponsor","segment":[1,2]}]}"""
        val anotherPage = """{"videoID":"target","segments":[{"cid":20,"category":"sponsor","segment":[1,2]}]}"""
        val unscoped = """{"videoID":"target","segments":[{"category":"sponsor","segment":[2,3]}]}"""
        val misses = listOf("[$collision]", "[$anotherPage]")
        for (body in misses) {
            val hedge = hedge()
            hedge.start()
            hedge.hedgeTimer()
            assertEquals(Wait, hedge.replied(b, SponsorBlock.pageReply(200, "target", page) { body }))
            val matching = SponsorBlock.pageReply(200, "target", page) { "[$unscoped,$anotherPage,$collision]" } as Reply.Found
            val winner = hedge.replied(a, matching) as Done
            assertEquals(a, winner.server)
            assertEquals(true, winner.found)
            assertEquals(2, SponsorBlock.parseAll(winner.body, "target").size)
            assertEquals(emptyList<RawSegment>(), SponsorBlock.parseAll(winner.body, "collision"))
        }
    }

    @Test
    fun anotherPageBucketSurvivesAnEarlierEmptyReply() {
        val page = VideoPage(aid = 1, cid = 10)
        val body = """[{"videoID":"target","segments":[{"cid":20,"category":"sponsor","segment":[1,2]}]}]"""
        val hedge = hedge()
        hedge.start()
        hedge.hedgeTimer()
        assertEquals(Wait, hedge.replied(a, Reply.Empty))
        val winner = hedge.replied(b, SponsorBlock.pageReply(200, "target", page) { body }) as Done
        assertEquals(b, winner.server)
        assertEquals(false, winner.found)
        assertEquals(1, SponsorBlock.parseAll(winner.body, "target", "20").size)
    }

    @Test
    fun startAsksTheFirstCandidateOnly() {
        assertEquals(Launch(a), hedge().start())
    }

    @Test
    fun aFastPrimaryFoundIsTheResultWithNoOtherRequest() {
        val hedge = hedge()
        hedge.start()
        assertEquals(Done(a, found.body), hedge.replied(a, found))
    }

    @Test
    fun aSilentPrimaryLetsTheTimerLaunchTheSecondWhichCanWin() {
        val hedge = hedge()
        hedge.start()
        assertEquals(Launch(b), hedge.hedgeTimer())
        assertEquals(Done(b, found.body), hedge.replied(b, found))
    }

    @Test
    fun theTimerLaunchesOneCandidateAtATimeAndNeverMoreThanTheList() {
        val hedge = hedge()
        hedge.start()
        assertEquals(Launch(b), hedge.hedgeTimer())
        assertEquals(Launch(c), hedge.hedgeTimer())
        assertEquals(Wait, hedge.hedgeTimer())
        assertEquals(Wait, hedge.hedgeTimer())
    }

    @Test
    fun aSlowPrimaryCanStillWinAfterTheSecondWasLaunched() {
        val hedge = hedge()
        hedge.start()
        hedge.hedgeTimer()
        assertEquals(Done(a, found.body), hedge.replied(a, found))
    }

    @Test
    fun aFailedPrimaryLaunchesTheSecondAtOnce() {
        val hedge = hedge()
        hedge.start()
        assertEquals(Launch(b), hedge.replied(a, failed))
        assertEquals(Done(b, found.body), hedge.replied(b, found))
    }

    @Test
    fun aFailureWhileAnotherRequestIsInFlightStillLaunchesTheNext() {
        val hedge = hedge()
        hedge.start()
        hedge.hedgeTimer()
        assertEquals(Launch(c), hedge.replied(b, failed))
    }

    @Test
    fun anEmptyIsHeldWhileOthersAreInFlightAndAFoundThenWins() {
        val hedge = hedge()
        hedge.start()
        hedge.hedgeTimer()
        assertEquals(Wait, hedge.replied(b, Reply.Empty))
        assertEquals(Done(a, found.body), hedge.replied(a, found))
    }

    @Test
    fun anEmptyIsTheResultOnceEveryLaunchedRequestHasFinished() {
        val hedge = hedge()
        hedge.start()
        hedge.hedgeTimer()
        assertEquals(Wait, hedge.replied(a, Reply.Empty))
        assertEquals(Done(a, "[]"), hedge.replied(b, failed))
    }

    @Test
    fun aLoneEmptyIsTheResultAtOnce() {
        val hedge = hedge()
        hedge.start()
        assertEquals(Done(a, "[]"), hedge.replied(a, Reply.Empty))
    }

    @Test
    fun theFirstEmptyIsTheOneHeld() {
        val hedge = hedge()
        hedge.start()
        hedge.hedgeTimer()
        assertEquals(Wait, hedge.replied(b, Reply.Empty))
        assertEquals(Done(b, "[]"), hedge.replied(a, Reply.Empty))
    }

    @Test
    fun nothingIsLaunchedAfterAnEmpty() {
        val hedge = hedge()
        hedge.start()
        hedge.hedgeTimer()
        hedge.replied(b, Reply.Empty)
        assertEquals(Wait, hedge.hedgeTimer())
        assertEquals(Done(b, "[]"), hedge.replied(a, failed))
    }

    @Test
    fun anEmptyStopsTheLaunchingEvenWhenTheFailureOfAnotherWouldHaveLaunched() {
        val hedge = hedge()
        hedge.start()
        hedge.hedgeTimer()
        hedge.replied(a, Reply.Empty)
        assertEquals(Done(a, "[]"), hedge.replied(b, failed))
    }

    @Test
    fun whenEveryCandidateFailsTheLastErrorIsReported() {
        val hedge = hedge()
        val last = IOException("last")
        hedge.start()
        assertEquals(Launch(b), hedge.replied(a, failed))
        assertEquals(Launch(c), hedge.replied(b, failed))
        assertEquals(Fail(last), hedge.replied(c, Reply.Failed(last)))
    }

    @Test
    fun noFailureIsFinalWhileARequestIsStillInFlight() {
        val hedge = hedge()
        hedge.start()
        hedge.hedgeTimer()
        hedge.hedgeTimer()
        assertEquals(Wait, hedge.replied(a, failed))
        assertEquals(Wait, hedge.replied(b, failed))
        assertEquals(Done(c, found.body), hedge.replied(c, found))
    }

    @Test
    fun aSingleCandidateFailingFails() {
        val hedge = Hedge(listOf(a))
        val error = IOException("down")
        hedge.start()
        assertEquals(Fail(error), hedge.replied(a, Reply.Failed(error)))
    }

    @Test
    fun repliesAndTimersAfterTheDecisionAreIgnored() {
        val hedge = hedge()
        hedge.start()
        hedge.hedgeTimer()
        assertEquals(Done(b, found.body), hedge.replied(b, found))
        assertEquals(Wait, hedge.replied(a, found))
        assertEquals(Wait, hedge.replied(a, Reply.Empty))
        assertEquals(Wait, hedge.hedgeTimer())
    }

    @Test
    fun repliesAfterAFailDecisionAreIgnored() {
        val hedge = Hedge(listOf(a))
        hedge.start()
        hedge.replied(a, failed)
        assertEquals(Wait, hedge.replied(a, found))
    }

    @Test
    fun aReplyFromAServerNotLaunchedIsRejected() {
        val hedge = hedge()
        hedge.start()
        assertThrows(IllegalArgumentException::class.java) { hedge.replied(b, found) }
    }

    @Test
    fun startingTwiceAndBadCandidatesAreRejected() {
        val hedge = hedge()
        hedge.start()
        assertThrows(IllegalStateException::class.java) { hedge.start() }
        assertThrows(IllegalArgumentException::class.java) { Hedge(emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { Hedge(listOf(a, a)) }
        assertThrows(IllegalArgumentException::class.java) { Hedge(listOf(a), maxInFlight = 0) }
    }

    @Test
    fun maxInFlightCapsConcurrentHedgesButFailuresBackfillRemainingCandidates() {
        val d = "https://d"
        val e = "https://e"
        val hedge = Hedge(listOf(a, b, c, d, e), maxInFlight = 2)
        assertEquals(Launch(a), hedge.start())
        assertEquals(Launch(b), hedge.hedgeTimer())
        // Concurrency cap reached: timer does not launch a third while 2 are in flight.
        assertEquals(Wait, hedge.hedgeTimer())
        // Failure frees a slot and immediately launches the next candidate.
        assertEquals(Launch(c), hedge.replied(a, failed))
        assertEquals(Wait, hedge.hedgeTimer())
        assertEquals(Launch(d), hedge.replied(b, failed))
        assertEquals(Launch(e), hedge.replied(c, failed))
        val done = hedge.replied(e, found) as Done
        assertEquals(Done(e, found.body), done)
        assertEquals(true, done.found)
    }

    @Test
    fun doneReportsWhetherResultHasSegments() {
        val h1 = hedge()
        h1.start()
        assertEquals(true, (h1.replied(a, found) as Done).found)
        val h2 = hedge()
        h2.start()
        assertEquals(false, (h2.replied(a, Reply.Empty) as Done).found)
    }
}

class ReplyTest {
    private fun of(code: Int, body: String = "") = Reply.of(code) { body }

    @Test
    fun aNonEmptyJsonArrayIsFound() {
        assertEquals(Reply.Found("""[{"videoID":"x"}]"""), of(200, """[{"videoID":"x"}]"""))
    }

    @Test
    fun anEmptyJsonArrayIsEmpty() {
        assertEquals(Reply.Empty, of(200, "[]"))
        assertEquals(Reply.Empty, of(200, " [ ] "))
    }

    @Test
    fun a404IsEmptyAndItsBodyIsNotRead() {
        assertEquals(Reply.Empty, Reply.of(404) { error("read") })
    }

    @Test
    fun aBodyThatIsNotAJsonArrayFails() {
        for (body in listOf("", "<html>", "{}", """{"a":[1]}""", "null", "[1,")) {
            assertEquals(body, true, of(200, body) is Reply.Failed)
        }
    }

    @Test
    fun anyOtherHttpCodeFailsAndItsBodyIsNotRead() {
        for (code in listOf(204, 301, 400, 403, 429, 500, 503)) {
            val reply = Reply.of(code) { error("read") }
            assertEquals("HTTP $code", (reply as Reply.Failed).error.message)
        }
    }

    @Test
    fun aBodyThatCannotBeReadFails() {
        val error = IOException("reset")
        assertEquals(Reply.Failed(error), Reply.of(200) { throw error })
    }
}
