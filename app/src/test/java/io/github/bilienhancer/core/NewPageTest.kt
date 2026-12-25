package io.github.bilienhancer.core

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
        val drawn = ArrayList<Pair<Any, BarTrack?>>()
        SponsorSkip.players = object : Players {
            override fun seekBar(bar: Any, container: Any) = Unit
            override fun functionWidget(widget: Any) = false
            override fun progress(step: Any, state: Any) = Unit
            override fun drawn(scope: Any, track: BarTrack?) {
                drawn.add(scope to track)
            }
            override fun window(session: Any) = Unit
            override fun titled(loader: ClassLoader, args: List<Any?>) = null
        }
        try {
            fun draw(ref: MethodRef, scope: String, track: () -> Unit = {}) {
                val after = router.decide(ref, call(scope)) as Outcome.After
                track()
                assertEquals(emptyList<Any>(), drawn.filter { it.first == scope })
                after.action()
            }
            draw(NewPage.bar, "flat") { router.decide(NewPage.flatTrack, call(100f, "flat", 5f, 6f, 7f, 50f, 0L)) }
            draw(NewPage.bar, "round") { router.decide(NewPage.roundTrack, call(120f, 10f, 100f, "round", 0f, 6f, 7f, 3f, 50f, 0L)) }
            draw(NewPage.bar, "no track")
            draw(NewPage.line, "line")
        } finally {
            SponsorSkip.players = null
        }
        assertEquals(listOf("flat" to BarTrack(5f, 6f, 100f, 7f), "round" to BarTrack(10f, 6f, 100f, 7f), "line" to null), drawn)
    }
}
