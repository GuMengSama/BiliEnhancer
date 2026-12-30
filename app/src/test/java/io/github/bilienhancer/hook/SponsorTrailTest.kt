package io.github.bilienhancer.hook

import android.app.Activity
import android.app.Application
import android.os.Looper
import io.github.bilienhancer.core.BranchLog
import io.github.bilienhancer.core.Config as Settings
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Findings
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.Trail
import io.github.bilienhancer.core.flags
import io.github.bilienhancer.fakehost.PlayerSeekService
import java.time.Duration
import kntr.common.trio.vertex.VertexContext
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What the notes of 空降助手 can tell apart, by a real player session over a made-up server. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SponsorTrailTest {
    private val log = RecordingLogger()
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val feature = Features.byKey(Features.SPONSOR_SKIP)!!
    private val settings = Settings(listOf(feature))
    private var at = 0
    private var seekFails = false
    private var answer: () -> String = { segment(10, 20) }

    private val sponsor = SponsorPlayers(testLoader, log, { true }, { throw it }, {}) { _, _, _ -> answer() }
    private val service = PlayerSeekService(
        VertexContext(CoroutineScope(Job()), contextAware(activity)),
        object : PlayerSeekService.Playable {
            override fun getCurrentPosition() = at * 1_000_000L shl 1
        },
        PlayerSeekService.Media(170_001L, 7L, PlayerSeekService.BusinessType()),
        PlayerSeekService.Controls(PlayerSeekService.PlaySpeedControllerImpl()),
    ) { if (seekFails) error("no such seek") else at = (it / 2_000_000L).toInt() }

    private fun segment(from: Int, to: Int, length: Int = 0) =
        """[{"videoID":"BV17x411w7KC","segments":[{"cid":"7","segment":[$from,$to],"category":"sponsor","UUID":"u","videoDuration":$length}]}]"""

    @After
    fun stop() {
        Trail.recorder = null
        settings.reload(flags())
    }

    private fun record() = BranchLog({ 0 }).also { Trail.recorder = it }

    private fun BranchLog.total(code: EventCode) = branches().firstOrNull { it.code == code }?.count ?: 0L

    private fun BranchLog.codes() = Findings.results(feature.key, branches()).map { it.code }

    private fun play(ms: Int) = repeat(ms / 250) {
        at += 250
        sponsor.progress(PlayerSeekService.Step(service), PlayerSeekService.State(180_000.milliseconds))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250))
        Thread.sleep(3)
    }

    @Test
    fun anAutomaticSkipIsOneChainUnderOneNumber() {
        val notes = record()
        play(12_000)
        val chain = listOf(
            EventCode.SPONSOR_LOOKUP, EventCode.SPONSOR_FOUND, EventCode.SPONSOR_DURATION_MATCHED, EventCode.SPONSOR_AUTO, EventCode.SPONSOR_SKIP_DECIDED, EventCode.SPONSOR_SEEK_DONE,
        )
        assertEquals(chain, notes.moments().map { it.code })
        assertEquals(listOf(1L), notes.branches().map { it.count }.distinct())
        assertEquals(1, notes.moments().map { it.operation }.distinct().size)
        assertTrue("SPONSOR_SEEK_DONE" in notes.codes())
    }

    @Test
    fun aSeekThePlayerRefusesIsToldApart() {
        seekFails = true
        val notes = record()
        play(12_000)
        assertTrue(notes.codes().toString(), "SPONSOR_SEEK_FAILED" in notes.codes())
        assertFalse("SPONSOR_SEEK_DONE" in notes.codes())
    }

    @Test
    fun noMarksAndMarksOfAnotherLengthAreToldApart() {
        answer = { "[]" }
        val none = record()
        play(3_000)
        assertEquals(1L, none.total(EventCode.SPONSOR_NO_SEGMENTS))
    }

    @Test
    fun marksOfAnotherCutAreFoundAndNotUsed() {
        answer = { segment(10, 20, length = 90) }
        val notes = record()
        play(12_000)
        assertEquals(listOf("SPONSOR_LOOKUP", "SPONSOR_FOUND"), notes.codes())
        assertEquals(0L, notes.total(EventCode.SPONSOR_SKIP_DECIDED))
    }

    @Test
    fun aManualCategoryShowsItsButtonAndGoesNowhere() {
        settings.reload(flags(strings = mapOf("sponsor_categories" to "sponsor=manual")))
        val notes = record()
        play(12_000)
        assertEquals(listOf(0L, 1L, 1L, 0L), listOf(EventCode.SPONSOR_AUTO, EventCode.SPONSOR_MANUAL, EventCode.SPONSOR_PROMPTED, EventCode.SPONSOR_SEEK_DONE).map { notes.total(it) })
        assertTrue("SPONSOR_PROMPTED" in notes.codes())
    }

    @Test
    fun aLookupThatFailsAndWorksLaterIsSaidToHaveRecovered() {
        answer = { error("down") }
        val notes = record()
        play(3_000)
        assertEquals(1L, notes.total(EventCode.SPONSOR_LOOKUP_FAILED))
        answer = { segment(80, 90) }
        play(62_000)
        assertEquals(1L, notes.total(EventCode.SPONSOR_RECOVERED))
        assertEquals("each lookup has its number", 2, notes.moments().map { it.operation }.distinct().size)
        assertTrue("SPONSOR_DURATION_MATCHED" in notes.codes())
    }
}
