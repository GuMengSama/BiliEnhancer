package io.github.bilienhancer.hook

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.allViews
import androidx.test.core.app.ApplicationProvider
import com.bilibili.base.BiliContext
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.VideoPage
import io.github.bilienhancer.fakehost.FakeOldWindow
import java.time.Duration
import org.junit.After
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
class OldWindowTest {
    private val log = RecordingLogger()
    private val failures = ArrayList<Throwable>()
    private val first = VideoPage(170_001L, 7L)
    private val second = VideoPage(170_002L, 8L)
    private val plain = VideoPage(170_003L, 9L)

    private val sponsor = SponsorPlayers(testLoader, log, { true }, { failures += it }, {}) { bvid, page, _ ->
        val start = if (page == first) 10 else 30
        if (page == plain) "[]"
        else """[{"videoID":"$bvid","segments":[{"cid":"${page.cid}","segment":[$start,${start + 10}],"category":"sponsor","UUID":"$start"}]}]"""
    }

    private val window = FakeOldWindow(ApplicationProvider.getApplicationContext())

    @After
    fun leave() {
        BiliContext.top = null
    }

    /** Lets the window play [ms] with [player], and the lookup of the marks finish on its own thread. */
    private fun play(player: FakeOldWindow.Player, ms: Int) {
        window.play(player)
        repeat(ms / 250) {
            if (it % 4 == 0) sponsor.oldWindow(window.step)
            player.goOn(250)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250))
            Thread.sleep(5)
        }
    }

    /** Whether the bar shows the green of a sponsor segment. */
    private fun marked(): Boolean {
        val bar = window.bar.apply { layout(0, 0, 60, 4) }
        val drawn = Bitmap.createBitmap(60, 4, Bitmap.Config.ARGB_8888).also { bar.draw(Canvas(it)) }
        return (0 until 60).any { x -> drawn.getPixel(x, 2).let { Color.green(it) > 100 && Color.red(it) < 50 } }
    }

    private fun page(shown: Boolean = true): Activity =
        Robolectric.buildActivity(Activity::class.java).run { if (shown) setup() else create() }.get().also { BiliContext.top = it }

    private fun Activity.button(text: String): View? =
        window.decorView.allViews.firstOrNull { it is TextView && it.text.toString() == text }

    @Test
    fun itSkipsInEveryVideoItPlaysAndMarksThem() {
        val player = FakeOldWindow.Player(first)
        play(player, 15_000)
        assertEquals(listOf(20_000), player.sought)
        assertTrue(marked())

        player.page = second
        player.at = 0
        play(player, 35_000)
        assertEquals(listOf(20_000, 40_000), player.sought)

        val next = FakeOldWindow.Player(plain)
        play(next, 5_000)
        assertFalse("the last player's marks are gone", marked())
        assertEquals(emptyList<Int>(), next.sought)
        assertEquals(emptyList<Throwable>(), failures)
        assertEquals(emptyList<String>(), log.warns)
    }

    @Test
    fun aSkipCanBeUndoneOnThePageBehindTheWindow() {
        val page = page()
        val player = FakeOldWindow.Player(first)
        play(player, 11_000)
        assertEquals(listOf(20_000), player.sought)
        page.button("撤销")!!.performClick()
        assertEquals(listOf(20_000, 10_000), player.sought)
        play(player, 9_000)
        assertEquals("what was undone plays", listOf(20_000, 10_000), player.sought)
    }

    @Test
    fun aClosedWindowTakesItsButtonAlong() {
        val page = page()
        val shown = FrameLayout(page).also { page.addContentView(it, ViewGroup.LayoutParams(60, 4)) }
        shown.addView(window.bar)
        play(FakeOldWindow.Player(first), 11_000)
        assertNotNull(page.button("撤销"))
        shown.removeView(window.bar)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertNull(page.button("撤销"))
        assertEquals(emptyList<Throwable>(), failures)
    }

    @Test
    fun theNextVideoTakesTheLastOnesButtonAway() {
        val page = page()
        play(FakeOldWindow.Player(first), 11_000)
        assertNotNull(page.button("撤销"))
        play(FakeOldWindow.Player(plain), 500)
        assertNull(page.button("撤销"))
    }

    @Test
    fun overAnotherAppItSkipsWithoutAButton() {
        val page = page(shown = false)
        val player = FakeOldWindow.Player(first)
        play(player, 11_000)
        assertEquals(listOf(20_000), player.sought)
        assertNull(page.button("撤销"))
        assertEquals(emptyList<Throwable>(), failures)
    }

    @Test
    fun aWindowWithoutAPlayerOrBuiltDifferentlyGoesWithoutAndTheFeatureStays() {
        window.play(null)
        sponsor.oldWindow(window.step)
        assertEquals(emptyList<String>(), log.warns)
        repeat(2) { sponsor.oldWindow(Any()) }
        assertEquals(1, log.warns.size)
        assertEquals(emptyList<Throwable>(), failures)
    }
}
