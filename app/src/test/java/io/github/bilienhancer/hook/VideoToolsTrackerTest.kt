package io.github.bilienhancer.hook

import android.app.Activity
import android.app.Application
import android.content.Intent
import io.github.bilienhancer.core.Bvid
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.VideoPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class VideoToolsTrackerTest {
    private class FakePlayer(var loaded: VideoPage?, override val perVideo: Boolean = false) : VideoPlayer {
        val seeks = ArrayList<Int>()
        override fun page() = loaded
        override fun position() = 0
        override fun speed() = 1f
        override fun seekTo(ms: Int): Boolean = seeks.add(ms)
    }

    private val first = VideoPage(170_001L, 1L)
    private val second = VideoPage(170_002L, 2L)
    private val activity = Activity()
    private val tracker = VideoToolsTracker(testLoader, RecordingLogger()) { null }

    private fun seek(page: VideoPage, ms: Long) = tracker.seekTo(activity, Bvid.of(page.aid), page.cid, ms)

    @Test
    fun aStaleTimestampIsRefusedAndTheNextOneStillSeeks() {
        val player = FakePlayer(first)
        tracker.bind(activity, player)
        player.loaded = second
        assertFalse(seek(first, 5_000))
        assertFalse(seek(second, -1))
        assertTrue(seek(second, 7_000))
        player.loaded = null
        assertFalse(seek(second, 8_000))
        player.loaded = second
        assertTrue(seek(second, 9_000))
        assertEquals(listOf(7_000, 9_000), player.seeks)
    }

    @Test
    fun betweenTwoVideosOfTheNewPageTheOneItWasOpenedWithIsNotOffered() {
        val opened = Robolectric.buildActivity(Activity::class.java, Intent().putExtra("bvid", Bvid.of(first.aid))).get()
        assertEquals(Bvid.of(first.aid), tracker.resolve(opened)?.bvid)

        val player = FakePlayer(second, perVideo = true)
        tracker.bind(opened, player)
        assertEquals(Bvid.of(second.aid), tracker.resolve(opened)?.bvid)
        player.loaded = null
        assertNull(tracker.resolve(opened))
    }

    @Test
    fun aNewPageOfAnotherShapeIsLeftAloneWithOneWarningPerReader() {
        val log = RecordingLogger()
        val failures = ArrayList<Throwable>()
        val tools = VideoToolsTracker(testLoader, log) { null }
        val sponsor = SponsorPlayers(testLoader, log, { true }, { failures += it }, {})
        repeat(3) {
            tools.onProgress("a step")
            sponsor.progress("a step", "a state")
        }
        assertEquals(emptyList<Throwable>(), failures)
        assertEquals(2, log.warns.size)
    }
}
