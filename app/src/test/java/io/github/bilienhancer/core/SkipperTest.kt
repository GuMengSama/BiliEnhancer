package io.github.bilienhancer.core

import io.github.bilienhancer.core.Skipper.Companion.ENTRY_MS
import io.github.bilienhancer.core.Step.Play
import io.github.bilienhancer.core.Step.Recheck
import io.github.bilienhancer.core.Step.Skip
import org.junit.Assert.assertEquals
import org.junit.Test

class SkipperTest {
    private val ad = Segment(30_000, 45_979, SegmentCategory.SPONSOR)
    private val skipper = Skipper(listOf(ad))

    @Test
    fun onlySeeksInsideTheEntryWindow() {
        assertEquals(Skip(ad), Skipper(listOf(ad)).step(30_000 + ENTRY_MS - 1))
        assertEquals(Play, skipper.step(30_000 + ENTRY_MS))
        assertEquals(Play, skipper.step(38_000))
        assertEquals(Play, skipper.step(45_978))
        assertEquals(Play, skipper.step(46_978))
    }

    @Test
    fun aSegmentStartingBeforeTheNextTickIsRecheckedAtItsStart() {
        assertEquals(Recheck(800), skipper.step(29_200))
        assertEquals(Recheck(1), skipper.step(29_999))
        assertEquals(Skip(ad), skipper.step(30_000))
    }

    @Test
    fun aSegmentStartingJustAfterAnotherIsRecheckedFromInsideTheFirst() {
        val later = Segment(40_300, 50_000, SegmentCategory.SPONSOR)
        val two = Skipper(listOf(ad, later))
        assertEquals(Play, two.step(38_000))
        assertEquals(Recheck(300), two.step(40_000))
        assertEquals(Skip(later), two.step(40_300))
    }

    @Test
    fun aShortSegmentIsNotSkippedAgainWhenTheSeekLandsInsideItsEntryWindow() {
        val blip = Segment(30_000, 31_000, SegmentCategory.SPONSOR)
        val s = Skipper(listOf(blip))
        assertEquals(Skip(blip), s.step(30_400))
        assertEquals(Play, s.step(30_900))
        assertEquals(Play, s.step(31_200))
        assertEquals(Play, s.step(32_300))
    }

    @Test
    fun seekingBackRearmsTheSkipOnlyBeforeTheSegmentStart() {
        assertEquals(Skip(ad), skipper.step(30_200))
        assertEquals(Play, skipper.step(46_000))
        assertEquals(Play, skipper.step(30_500))
        assertEquals(Play, skipper.step(20_000))
        assertEquals(Recheck(500), skipper.step(29_500))
        assertEquals(Skip(ad), skipper.step(30_100))
    }

    @Test
    fun theSegmentSkippedBeforeAnotherDoesNotBlockGoingBackIntoTheEarlierOne() {
        val first = Segment(10_000, 20_000, SegmentCategory.SPONSOR)
        val second = Segment(30_000, 40_000, SegmentCategory.SPONSOR)
        val s = Skipper(listOf(first, second))
        assertEquals(Skip(first), s.step(10_100))
        assertEquals(Skip(second), s.step(30_100))
        assertEquals(Skip(first), s.step(10_500))
    }

    @Test
    fun manualSegmentPromptsOnceWithinEntryWindowAndRearmsBeforeStart() {
        val selfPromo = Segment(20_000, 35_000, SegmentCategory.SELFPROMO)
        val s = Skipper(emptyList(), manual = listOf(selfPromo))
        assertEquals(Recheck(500), s.step(19_500))
        assertEquals(Step.Prompt(selfPromo), s.step(20_200))
        assertEquals(Play, s.step(20_800))
        assertEquals(Play, s.step(25_000))
        assertEquals(Play, s.step(15_000))
        assertEquals(Step.Prompt(selfPromo), s.step(20_100))
    }

    @Test
    fun autoSkipTakesPriorityOverManualPromptAtSamePosition() {
        val autoSeg = Segment(10_000, 20_000, SegmentCategory.SPONSOR)
        val manualSeg = Segment(10_000, 25_000, SegmentCategory.SELFPROMO)
        val s = Skipper(listOf(autoSeg), manual = listOf(manualSeg))
        assertEquals(Skip(autoSeg), s.step(10_100))
        // Landing at autoSeg.end (inside manualSeg, > ENTRY_MS after manualSeg.start) still prompts once.
        assertEquals(Step.Prompt(manualSeg), s.step(20_000))
        assertEquals(Play, s.step(20_500))
    }

    @Test
    fun recheckUsesWallTimeAtTheCurrentPlaybackSpeed() {
        assertEquals(Recheck(751), skipper.step(28_499, speed = 2f))
        assertEquals(Recheck(1), skipper.step(29_999, speed = 2f))
        assertEquals(Play, skipper.step(29_500, speed = 0.5f))
        assertEquals(Recheck(800), skipper.step(29_200, speed = Float.NaN))
        assertEquals(Play, skipper.step(32_000, speed = 2f))
    }

    @Test
    fun lateIntroCanCatchAnOpeningSegmentOnlyOnTheNextSample() {
        val intro = Segment(800, 15_000, SegmentCategory.SPONSOR)
        val s = Skipper(listOf(intro))
        assertEquals(Play, s.step(4_000))
        s.allowLateIntro()
        assertEquals(Skip(intro), s.step(4_000))
        assertEquals(Recheck(800), s.step(0))
        assertEquals(Play, s.step(4_000))

        val late = Skipper(listOf(intro))
        late.allowLateIntro()
        assertEquals(Play, late.step(10_000))
        assertEquals(Play, late.step(4_000))

        skipper.allowLateIntro()
        assertEquals(Play, skipper.step(33_000))
    }

    @Test
    fun suppressedSegmentsStayQuietThroughAnEarlyLandingAndRearmBeforeStart() {
        val manualAd = Segment(ad.start, ad.end, SegmentCategory.SELFPROMO)
        val s = Skipper(listOf(ad), listOf(manualAd))
        s.suppressAt(30_300)
        assertEquals(Recheck(400), s.step(29_600))
        assertEquals(Recheck(100), s.step(29_900))
        assertEquals(Play, s.step(30_000))
        assertEquals(Play, s.step(30_200))
        assertEquals(Recheck(250), s.step(29_750))
        assertEquals(Skip(ad), s.step(30_000))
        assertEquals(Step.Prompt(manualAd), s.step(30_000))
    }

    @Test
    fun goingBackBelowAnEarlyLandingRearmsSuppressedSegments() {
        skipper.suppressAt(30_300)
        assertEquals(Recheck(400), skipper.step(29_600))
        assertEquals(Recheck(500), skipper.step(29_500))
        assertEquals(Skip(ad), skipper.step(30_000))
    }

}
