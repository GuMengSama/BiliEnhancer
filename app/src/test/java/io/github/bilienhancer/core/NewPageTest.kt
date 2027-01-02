package io.github.bilienhancer.core

import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds
import org.junit.Assert.assertEquals
import org.junit.Test

class NewPageTest {
    private val sponsor = Features.byKey(Features.SPONSOR_SKIP)!!
    private val config = Config(listOf(sponsor)).apply { reload(flags(Features.SPONSOR_SKIP to true)) }
    private val router = Router(listOf(sponsor), config, RecordingLogger())

    private fun call(vararg args: Any?, receiver: Any = Any()) =
        Call(args.toList(), Any::class.java, args.map { Any::class.java }, javaClass.classLoader!!, javaClass, receiver)

    private class Seen : Players {
        val drawn = ArrayList<Pair<Any, BarTrack?>>()
        val windows = ArrayList<Any>()

        override fun seekBar(bar: Any, container: Any) = Unit
        override fun functionWidget(widget: Any) = false
        override fun progress(step: Any, state: Any) = Unit
        override fun drawn(scope: Any, track: BarTrack?) {
            drawn += scope to track
        }
        override fun storyBar(bar: Any) = Unit

        override fun oldWindow(step: Any) {
            windows += step
        }
        override fun window(session: Any) {
            windows += session
        }
        override fun windowBar(modifier: Any) = "marked $modifier"
        override fun titled(loader: ClassLoader, args: List<Any?>) = args.map { "badged $it" }
    }

    /** The value the host hands over, which Kotlin keeps to itself. */
    private val Duration.raw: Long get() = Duration::class.java.getDeclaredField("rawValue").apply { isAccessible = true }.getLong(this)

    @Test
    fun readsAndWritesTheHostsDurations() {
        for (duration in listOf(0.milliseconds, 95_600.milliseconds, 1_999_999.nanoseconds, 200.days / 10)) {
            assertEquals(duration.toString(), duration.inWholeMilliseconds.toInt(), NewPage.millis(duration.raw))
        }
        assertEquals(0, NewPage.millis((-5).milliseconds.raw))
        assertEquals(Int.MAX_VALUE, NewPage.millis(Duration.INFINITE.raw))
        for (ms in listOf(0, 1, 136_200, 100_000_000)) assertEquals(ms.milliseconds.raw, NewPage.duration(ms))
    }

    @Test
    fun aBarIsMarkedOnTheTrackItDrewAndOnlyAfterwards() {
        val seen = Seen()
        val drawn = seen.drawn
        val line = CanvasDrawScope()
        SponsorSkip.players = seen
        try {
            fun draw(ref: MethodRef, scope: Any, track: () -> Unit = {}) {
                val after = router.decide(ref, call(scope)) as Outcome.After
                track()
                assertEquals(emptyList<Any>(), drawn.filter { it.first == scope })
                after.action()
            }
            draw(NewPage.bar, "flat") { router.decide(NewPage.flatTrack, call(100f, "flat", 5f, 6f, 7f, 50f, 0L)) }
            draw(NewPage.bar, "flat 9.26") { router.decide(NewPage.flatTrack, call(100f, 5f, 6f, 7f, 50f, 0L, "flat 9.26")) }
            draw(NewPage.bar, "round") { router.decide(NewPage.roundTrack, call(120f, 10f, 100f, "round", 0f, 6f, 7f, 3f, 50f, 0L)) }
            draw(NewPage.bar, "no track")
            draw(NewPage.line, line)
            assertEquals(Outcome.Proceed, router.decide(NewPage.line, call("layer scope")))
        } finally {
            SponsorSkip.players = null
        }
        val flat = BarTrack(5f, 6f, 100f, 7f)
        assertEquals(listOf("flat" to flat, "flat 9.26" to flat, "round" to BarTrack(10f, 6f, 100f, 7f), line to null), drawn)
    }

    @Test
    fun aSmallWindowIsTakenUpWhileItIsOpenAndItsBarIsMarked() {
        val seen = Seen()
        SponsorSkip.players = seen
        try {
            router.decide(oldWindowStep, call(receiver = "step"))
            router.decide(NewPage.windowContent, call("session", "state"))
            assertEquals(listOf<Any>("step", "session"), seen.windows)
            assertEquals(
                Outcome.Rewrite(listOf(0, 5L, 9L, "composer", "marked modifier")),
                router.decide(NewPage.windowBar, call(0, 5L, 9L, "composer", "modifier")),
            )
        } finally {
            SponsorSkip.players = null
        }
    }

    @Test
    fun theTitleIsKnownBeforeTheSegmentsAreTurnedOn() {
        val tools = Features.byKey(Features.VIDEO_TOOLS)!!
        val config = Config(listOf(tools)).apply { reload(flags(Features.VIDEO_TOOLS to true)) }
        SponsorSkip.players = Seen()
        try {
            assertEquals(
                Outcome.Rewrite(listOf("badged title")),
                Router(listOf(tools), config, RecordingLogger()).decide(NewPage.title, call("title")),
            )
        } finally {
            SponsorSkip.players = null
        }
    }
}
