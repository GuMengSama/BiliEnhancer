package io.github.bilienhancer.hook

import android.app.Activity
import android.app.Application
import android.content.Context
import androidx.activity.contextaware.ContextAware
import androidx.activity.contextaware.ContextAwareHelper
import androidx.activity.contextaware.OnContextAvailableListener
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.VideoPage
import io.github.bilienhancer.fakehost.PlayerSeekService
import kntr.common.trio.vertex.VertexContext
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class NewPlayerTest {
    private val log = RecordingLogger()
    private val activity = Robolectric.buildActivity(Activity::class.java).get()
    private val scope = CoroutineScope(Job())
    private val sought = ArrayList<Long>()

    /** The player holds its service weakly. */
    private var kept: Any? = null

    private fun service(page: ContextAware? = contextAware(activity), seek: (Long) -> Unit = { sought += it }) = PlayerSeekService(
        VertexContext(scope, page),
        object : PlayerSeekService.Playable {
            override fun getCurrentPosition() = 5_000 * 1_000_000L shl 1
        },
        PlayerSeekService.Media(170_001L, 7L, PlayerSeekService.BusinessType()),
        PlayerSeekService.Controls(PlayerSeekService.PlaySpeedControllerImpl()),
        seek,
    )

    @Test
    fun thePlayerAnswersUntilItsPageMovesOn() {
        val player = NewPlayer(service().also { kept = it }, NewPageReader(log))
        assertSame(activity, player.activity)
        assertEquals(VideoPage(170_001L, 7L), player.page())
        assertEquals(5_000, player.position())
        assertEquals(1.5f, player.speed())
        assertTrue(player.seekTo(9_000))
        assertEquals(listOf(9_000 * 1_000_000L shl 1), sought)

        scope.cancel()
        assertNull(player.page())
        assertFalse(player.seekTo(9_000))
        assertEquals(emptyList<String>(), log.warns)
    }

    @Test
    fun aPositionThatFailsLaterEndsTheNewPageAndNotTheFeature() {
        var reads = 0
        val service = PlayerSeekService(
            VertexContext(scope, contextAware(activity)),
            object : PlayerSeekService.Playable {
                override fun getCurrentPosition(): Long = if (++reads > 1) error("released") else 5_000 * 1_000_000L shl 1
            },
            PlayerSeekService.Media(170_001L, 7L, PlayerSeekService.BusinessType()),
            PlayerSeekService.Controls(PlayerSeekService.PlaySpeedControllerImpl()),
        ) { }
        kept = service
        val failures = ArrayList<Throwable>()
        val sponsor = SponsorPlayers(testLoader, log, { true }, { failures += it }, {})
        repeat(3) { sponsor.progress(PlayerSeekService.Step(service), PlayerSeekService.State(3.minutes)) }
        assertEquals(2, reads)
        assertEquals(emptyList<Throwable>(), failures)
        assertEquals(1, log.warns.size)
    }

    @Test
    fun aSeekThatFailsEndsTheNewPageAndNotTheFeature() {
        val reader = NewPageReader(log)
        val player = NewPlayer(service { error("another way to seek") }.also { kept = it }, reader)
        assertFalse(player.seekTo(9_000))
        assertFalse(player.seekTo(9_000))
        assertNull(reader.read { 1 })
        assertEquals(1, log.warns.size)
    }

    @Test
    fun aPlayerWhosePageCannotBeFoundIsNotTakenUp() {
        val failures = ArrayList<Throwable>()
        val sponsor = SponsorPlayers(testLoader, log, { true }, { failures += it }, {})
        val step = PlayerSeekService.Step(service(page = null))
        repeat(3) { sponsor.progress(step, PlayerSeekService.State(3.minutes)) }
        assertEquals(emptyList<Throwable>(), failures)
        assertEquals(1, log.warns.size)
    }
}

internal fun contextAware(context: Context) = object : ContextAware {
    private val helper = ContextAwareHelper().apply { dispatchOnContextAvailable(context) }
    override fun peekAvailableContext() = helper.peekAvailableContext()
    override fun addOnContextAvailableListener(listener: OnContextAvailableListener) = helper.addOnContextAvailableListener(listener)
    override fun removeOnContextAvailableListener(listener: OnContextAvailableListener) = helper.removeOnContextAvailableListener(listener)
}
