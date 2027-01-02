package io.github.bilienhancer.hook

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.core.view.allViews
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.VideoPage
import io.github.bilienhancer.fakehost.FakeOldWindow
import io.github.bilienhancer.fakehost.FakeStoryPage
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StoryBarTest {
    private val log = RecordingLogger()
    private val failures = ArrayList<Throwable>()
    private val first = VideoPage(170_001L, 7L)
    private val second = VideoPage(170_002L, 8L)
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

    private val sponsor = SponsorPlayers(testLoader, log, { true }, { failures += it }, {}) { bvid, page, _ ->
        val start = if (page == first) 10 else 30
        """[{"videoID":"$bvid","segments":[{"cid":"${page.cid}","segment":[$start,${start + 10}],"category":"sponsor","UUID":"$start"}]}]"""
    }

    private val player = FakeOldWindow.Player(first)
    private val story = FakeStoryPage(activity, player)

    private fun play(ms: Int) = repeat(ms / 250) {
        player.goOn(250)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250))
    }

    /** Returns once the marks of [page] are there, which another thread looks up. */
    private fun swipeTo(page: VideoPage, bar: View) {
        sponsor.storyBar(bar)
        player.page = page
        player.at = 0
        player.goOn(0)
        val deadline = System.nanoTime() + 10_000_000_000
        while (marks(bar).isEmpty()) {
            check(System.nanoTime() < deadline) { "no marks for $page" }
            Thread.sleep(5)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    /** Where the bar of a minute, one pixel a second, shows the green of a sponsor segment. */
    private fun marks(bar: View): List<Int> {
        bar.layout(0, 0, 60, 4)
        val drawn = Bitmap.createBitmap(60, 4, Bitmap.Config.ARGB_8888).also { bar.draw(Canvas(it)) }
        return (0 until 60).filter { x -> drawn.getPixel(x, 2).let { Color.green(it) > 100 && Color.red(it) < 50 } }
    }

    private fun button(text: String): View? =
        activity.window.decorView.allViews.firstOrNull { it is TextView && it.text.toString() == text }

    @Test
    fun everyVideoSwipedToSkipsAndOnlyItsOwnBarIsMarked() {
        val (one, two) = story.bar() to story.bar()
        swipeTo(first, one)
        play(11_000)
        assertEquals(listOf(20_000), player.sought)
        assertEquals((10 until 20).toList(), marks(one))
        assertNotNull(button("撤销"))

        swipeTo(second, two)
        play(1_000)
        assertNull("the last video's button is gone", button("撤销"))
        assertEquals(emptyList<Int>(), marks(one))
        assertEquals((30 until 40).toList(), marks(two))
        play(30_000)
        assertEquals(listOf(20_000, 40_000), player.sought)

        swipeTo(first, one)
        play(11_000)
        assertEquals("a bar is used again", (10 until 20).toList(), marks(one))
        assertEquals(listOf(20_000, 40_000, 20_000), player.sought)
        assertEquals(emptyList<Throwable>(), failures)
        assertEquals(emptyList<String>(), log.warns)
    }

    @Test
    fun aSkipCanBeUndone() {
        swipeTo(first, story.bar())
        play(11_000)
        button("撤销")!!.performClick()
        play(9_000)
        assertEquals("what was undone plays", listOf(20_000, 10_000), player.sought)
    }

    @Test
    fun aVideoThatStartsOverSkipsAgain() {
        swipeTo(first, story.bar())
        play(11_000)
        player.at = 0
        play(11_000)
        assertEquals(listOf(20_000, 20_000), player.sought)
    }

    @Test
    fun aPageWithoutAPlayerOrBuiltDifferentlyGoesWithoutAndTheFeatureStays() {
        sponsor.storyBar(FakeStoryPage(activity, null).bar())
        assertTrue(log.warns.isEmpty())
        val other = SponsorPlayers(testLoader, log, { true }, { failures += it }, {}) { _, _, _ -> "[]" }
        repeat(2) { other.storyBar(View(activity)) }
        assertEquals(1, log.warns.size)
        assertFalse(failures.isNotEmpty())
    }
}
