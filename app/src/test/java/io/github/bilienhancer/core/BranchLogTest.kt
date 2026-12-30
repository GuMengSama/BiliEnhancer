package io.github.bilienhancer.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class BranchLogTest {
    private var now = 0L
    private var told = 0
    private val log = BranchLog({ now }, limit = 3) { told++ }

    @After
    fun stop() {
        Trail.recorder = null
    }

    @Test
    fun totalsStayWholeWhileOnlyTheLatestMomentsAreKept() {
        Trail.recorder = log
        for (i in 0 until 1000) {
            now = i * 10_000L
            Trail.note("feed_ad", EventCode.FEED_CARDS_SEEN, 20)
        }
        assertEquals(listOf(Branch("feed_ad", EventCode.FEED_CARDS_SEEN, 20_000, 0, 9_990_000)), log.branches())
        assertEquals(listOf(9_970_000L, 9_980_000L, 9_990_000L), log.moments().map { it.at })
        assertEquals(1000, told)
    }

    @Test
    fun theSameWithinASecondIsOneMomentAndAnotherRequestIsItsOwn() {
        repeat(5) {
            now = it * 100L
            log.note("sponsor_skip", EventCode.SPONSOR_SERVER_FAILED, 1, operation = 1)
        }
        log.note("sponsor_skip", EventCode.SPONSOR_SERVER_FAILED, 1, operation = 2)
        assertEquals(listOf(1 to 5L, 2 to 1L), log.moments().map { it.operation to it.count })
        assertEquals(6L, log.branches().single().count)
    }

    @Test
    fun nothingToCountOrARecorderThatThrowsChangesNothingForTheFeature() {
        Trail.recorder = log
        Trail.note("feed_ad", EventCode.FEED_CARDS_REMOVED, 0)
        assertEquals(emptyList<Branch>(), log.branches())
        Trail.recorder = Trail.Recorder { _, _, _, _ -> error("full") }
        Trail.note("feed_ad", EventCode.FEED_CARDS_REMOVED)
    }
}
