package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SponsorPlaybackTest {
    @Test
    fun onlyAnObservedContinuousOpeningCanCatchUp() {
        val playback = SponsorPlayback()
        playback.sample(0, 100, 2f)
        playback.sample(2_000, 1_100, 2f)
        playback.sample(4_000, 2_100, 2f)
        assertTrue(playback.continuousIntro)
        assertEquals(2f, playback.speed)
        playback.sample(8_000, 2_200, 2f)
        playback.sample(8_200, 2_300, 2f)
        assertFalse(playback.continuousIntro)
    }

    @Test
    fun aResumeRewindOrExplicitReviewCannotTriggerCatchUp() {
        val resumed = SponsorPlayback()
        resumed.sample(3_000, 100, null)
        assertFalse(resumed.continuousIntro)
        val rewind = SponsorPlayback()
        rewind.sample(1_000, 100, null)
        rewind.sample(0, 1_100, null)
        assertFalse(rewind.continuousIntro)
        val review = SponsorPlayback()
        review.sought()
        review.sample(100, 1_100, null)
        assertFalse(review.continuousIntro)
    }

    @Test
    fun speedCanBeEstimatedWhenTheHostDoesNotExposeIt() {
        val playback = SponsorPlayback()
        playback.sample(0, 0, null)
        playback.sample(1_500, 1_000, Float.NaN)
        assertEquals(1.5f, playback.speed)
        playback.sample(1_500, 2_000, null)
        assertEquals(1.5f, playback.speed)
        playback.sample(10_000, 3_000, null)
        assertEquals(1.5f, playback.speed)
    }
}
