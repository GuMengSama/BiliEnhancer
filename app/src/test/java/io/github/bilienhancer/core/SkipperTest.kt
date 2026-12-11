package io.github.bilienhancer.core

import io.github.bilienhancer.core.Skipper.Companion.ENTRY_MS
import io.github.bilienhancer.core.Skipper.Companion.TICK_MS
import io.github.bilienhancer.core.Step.Play
import io.github.bilienhancer.core.Step.Recheck
import io.github.bilienhancer.core.Step.Skip
import org.junit.Assert.assertEquals
import org.junit.Test

class SkipperTest {
    private val ad = Segment(30_000, 45_979, SegmentCategory.SPONSOR)
    private val skipper = Skipper(listOf(ad))

    @Test
    fun playsWhereNoSegmentIsNear() {
        assertEquals(Play, skipper.step(0))
        assertEquals(Play, skipper.step(25_000))
        assertEquals(Play, skipper.step(30_000 - TICK_MS))
        assertEquals(Play, skipper.step(60_000))
        assertEquals(Play, Skipper(emptyList()).step(30_000))
    }

    @Test
    fun skipsAtTheStartAndThroughoutTheEntryWindow() {
        assertEquals(Skip(ad), Skipper(listOf(ad)).step(30_000))
        assertEquals(Skip(ad), Skipper(listOf(ad)).step(30_999))
        assertEquals(Skip(ad), Skipper(listOf(ad)).step(30_000 + ENTRY_MS - 1))
    }

    @Test
    fun aSeekThatLandsDeeperThanTheEntryWindowPlaysTheSegment() {
        assertEquals(Play, skipper.step(30_000 + ENTRY_MS))
        assertEquals(Play, skipper.step(38_000))
        assertEquals(Play, skipper.step(45_978))
        assertEquals(Play, skipper.step(46_978))
    }

    @Test
    fun theEndIsExclusive() {
        assertEquals(Play, skipper.step(45_979))
    }

    @Test
    fun aSegmentStartingBeforeTheNextTickIsRecheckedAtItsStart() {
        assertEquals(Recheck(800), skipper.step(29_200))
        assertEquals(Recheck(1), skipper.step(29_999))
        assertEquals(Skip(ad), skipper.step(30_000))
    }

    @Test
    fun aSegmentAWholeTickAwayIsLeftToTheNextTick() {
        assertEquals(Play, skipper.step(29_000))
        assertEquals(Skip(ad), skipper.step(30_100))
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
    fun aSkipThatLandsShortOfTheEndDoesNotSkipAgain() {
        val s = Skipper(listOf(ad))
        assertEquals(Skip(ad), s.step(30_400))
        assertEquals(Play, s.step(45_500))
        assertEquals(Play, s.step(46_000))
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
    fun aShortSegmentIsNotSkippedFromPastItsEnd() {
        val blip = Segment(30_000, 31_000, SegmentCategory.SPONSOR)
        assertEquals(Play, Skipper(listOf(blip)).step(31_500))
    }

    @Test
    fun draggingBackIntoTheSegmentJustSkippedPlaysIt() {
        val s = Skipper(listOf(ad))
        assertEquals(Skip(ad), s.step(30_200))
        assertEquals(Play, s.step(46_000))
        assertEquals(Play, s.step(30_500))
        assertEquals(Play, s.step(31_500))
        assertEquals(Play, s.step(33_000))
    }

    @Test
    fun goingBackBeforeTheStartArmsTheSegmentAgain() {
        val s = Skipper(listOf(ad))
        assertEquals(Skip(ad), s.step(30_200))
        assertEquals(Play, s.step(46_000))
        assertEquals(Play, s.step(20_000))
        assertEquals(Recheck(500), s.step(29_500))
        assertEquals(Skip(ad), s.step(30_100))
    }

    @Test
    fun aSegmentLeftByASeekWithoutSkippingStillSkipsOnReentry() {
        val s = Skipper(listOf(ad))
        assertEquals(Play, s.step(38_000))
        assertEquals(Play, s.step(10_000))
        assertEquals(Skip(ad), s.step(30_500))
    }

    @Test
    fun skipsEachOfSeveralSegmentsInTurn() {
        val first = Segment(10_000, 12_000, SegmentCategory.SPONSOR)
        val second = Segment(12_300, 20_000, SegmentCategory.SPONSOR)
        val s = Skipper(listOf(first, second))
        assertEquals(Skip(first), s.step(10_200))
        assertEquals(Skip(second), s.step(12_400))
        assertEquals(Play, s.step(20_100))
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
}
