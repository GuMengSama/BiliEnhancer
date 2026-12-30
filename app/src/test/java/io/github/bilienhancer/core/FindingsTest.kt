package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FindingsTest {
    private fun health(calls: Long, runs: Long, hits: Long? = 0, counted: Long = 0) = Samples.normal().copy(
        points = Samples.normal().points.map { it.copy(calls = calls) }, rules = listOf(RuleReport(Features.FEED_AD, 0, "m", runs, hits, counted)),
    ).health().first { it.feature.key == Features.FEED_AD }

    private fun results(feature: String, vararg totals: Pair<EventCode, Long>) = Findings.results(feature, totals.map { (code, count) -> Branch(feature, code, count, 1, 2) })

    @Test
    fun eachWayToSeeNoEffectIsToldApart() {
        assertEquals("ENTRY_NOT_CALLED", Findings.of(health(calls = 0, runs = 0)).code)
        assertEquals("RULE_NOT_RUN", Findings.of(health(calls = 5, runs = 0)).code)
        assertEquals("RULE_NO_EFFECT", Findings.of(health(calls = 5, runs = 5)).code)
        assertEquals("EFFECT_UNKNOWN", Findings.of(health(calls = 5, runs = 5, hits = null)).code)
        assertEquals("RULE_COUNTED", Findings.of(health(calls = 5, runs = 5, counted = 2)).code)
    }

    @Test
    fun aFeedWithoutAdsIsNoFault() {
        val feed = results(Features.FEED_AD, EventCode.FEED_CARDS_SEEN to 40, EventCode.FEED_NO_MATCH to 2)
        assertEquals(listOf("FEED_CARDS_SEEN", "FEED_NO_MATCH"), feed.map { it.code })
        val removed = results(Features.FEED_AD, EventCode.FEED_REWRITTEN to 3, EventCode.FEED_CARDS_REMOVED to 4).single().text
        assertTrue(removed, "3 次" in removed && "移除整卡 4 张" in removed)
        assertEquals("no notes, no claim", emptyList<Finding>(), Findings.results(Features.FEED_AD, emptyList()))
    }

    @Test
    fun aSkipIsOnlySaidToHaveHappenedWhenThePlayerTookIt() {
        val found = arrayOf<Pair<EventCode, Long>>(EventCode.SPONSOR_LOOKUP to 1, EventCode.SPONSOR_FOUND to 2, EventCode.SPONSOR_DURATION_MATCHED to 2, EventCode.SPONSOR_AUTO to 2)
        assertTrue("SPONSOR_SEEK_DONE" in results(Features.SPONSOR_SKIP, *found, EventCode.SPONSOR_SKIP_DECIDED to 1, EventCode.SPONSOR_SEEK_DONE to 1).map { it.code })
        val refused = results(Features.SPONSOR_SKIP, *found, EventCode.SPONSOR_SKIP_DECIDED to 1, EventCode.SPONSOR_SEEK_FAILED to 1).map { it.code }
        assertTrue(refused.toString(), "SPONSOR_SEEK_FAILED" in refused && "SPONSOR_SEEK_DONE" !in refused)
        assertTrue(results(Features.SPONSOR_SKIP, *found).last().text.startsWith("没有跳转"))
    }
}
