package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Test

class FullscreenRelateTest {
    private val counts = BlockCounts()
    private val config = Config(listOf(fullscreenRelate)).apply { reload(flags(Features.FULLSCREEN_RELATE to true)) }
    private val router = Router(listOf(fullscreenRelate), config, RecordingLogger(), counts = counts)

    /** What the player of [page] is told when Bilibili itself answers [original]. */
    private fun ask(ref: MethodRef, returns: Class<*>, original: Any?, page: Any = Any()): Any? =
        (router.decide(ref, Call(emptyList(), returns, receiver = page)) as Outcome.Transform).result(original)

    private fun askOld(original: Boolean, page: Any) = ask(FullscreenRelate.shown, Boolean::class.javaPrimitiveType!!, original, page)

    @Test
    fun neitherPageShowsRecommendations() {
        val content = { _: Any, _: Any, _: Any -> }
        assertEquals(false, askOld(true, Any()))
        assertEquals(null, ask(FullscreenRelate.newContent, Function3::class.java, content))
        assertEquals(2, counts[Features.FULLSCREEN_RELATE])
    }

    @Test
    fun aPageCountsOnceAndOnlyWhenItHadSomeToShow() {
        val page = Any()
        for (original in listOf(false, true, false, true)) assertEquals(false, askOld(original, page))
        assertEquals(1, counts[Features.FULLSCREEN_RELATE])
        askOld(false, Any())
        assertEquals(1, counts[Features.FULLSCREEN_RELATE])
    }

    @Test
    fun goingBackToAPageDoesNotCountItAgain() {
        val pages = listOf(Any(), Any())
        for (page in pages + pages) askOld(true, page)
        assertEquals(2, counts[Features.FULLSCREEN_RELATE])
    }
}
