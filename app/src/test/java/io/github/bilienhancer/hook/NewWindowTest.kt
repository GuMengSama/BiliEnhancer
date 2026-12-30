package io.github.bilienhancer.hook

import android.app.Application
import android.os.Looper
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.VideoPage
import io.github.bilienhancer.fakehost.FakeWindow
import io.github.bilienhancer.fakehost.PlayerSeekService
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class NewWindowTest {
    private val log = RecordingLogger()
    private val failures = ArrayList<Throwable>()
    private val scope = CoroutineScope(Job())
    private val sought = ArrayList<Long>()
    private val first = VideoPage(170_001L, 7L)
    private val second = VideoPage(170_002L, 8L)

    private val sponsor = SponsorPlayers(testLoader, log, { true }, { failures += it }, {}) { bvid, page, _ ->
        val start = if (page == first) 10 else 30
        """[{"videoID":"$bvid","segments":[{"cid":"${page.cid}","segment":[$start,${start + 10}],"category":"sponsor","UUID":"$start"}]}]"""
    }

    private fun item(page: VideoPage) = FakeWindow.Item(page.cid, page.aid)

    private fun window(item: FakeWindow.Item = item(first)): FakeWindow {
        lateinit var window: FakeWindow
        window = FakeWindow(scope, PlayerSeekService.Controls(PlayerSeekService.PlaySpeedControllerImpl()), item) {
            sought += it
            window.at = it.toInt()
        }
        return window
    }

    /** Lets the window play [ms], and the lookup of the marks finish on its own thread. */
    private fun FakeWindow.play(ms: Int) = repeat(ms / 250) {
        at += 250
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250))
        Thread.sleep(5)
    }

    @Test
    fun theSmallWindowSkipsInEveryVideoItPlaysUntilItCloses() {
        val window = window()
        sponsor.window(window)
        window.play(15_000)
        assertEquals(listOf(20_000L), sought)

        window.at = 0
        window.d.value = item(second)
        sponsor.window(window)
        window.play(35_000)
        assertEquals(listOf(20_000L, 40_000L), sought)

        scope.cancel()
        window.at = 25_000
        window.play(10_000)
        assertEquals(listOf(20_000L, 40_000L), sought)
        assertEquals("nothing asks a closed window", Duration.ZERO, shadowOf(Looper.getMainLooper()).nextScheduledTaskTime)
        assertEquals(emptyList<Throwable>(), failures)
        assertEquals(emptyList<String>(), log.warns)
    }

    @Test
    fun aWindowBuiltDifferentlyGoesWithoutAndTheFeatureStays() {
        repeat(2) { sponsor.window(Any()) }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(emptyList<Throwable>(), failures)
        assertEquals(1, log.warns.size)
    }
}
