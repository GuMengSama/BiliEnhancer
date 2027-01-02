package io.github.bilienhancer.core

import com.bilibili.bililive.biz.livehome.indexfeed.ui.live.home.LiveHomeFragment
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoRefreshTest {
    /** Like R8's merged lambdas: the object it was made by in a field that says nothing. */
    class Callback(@JvmField val b: Any?, @JvmField val a: Int) : () -> Unit {
        override fun invoke() = Unit
    }

    data class Shown(val visible: Boolean, val allowed: Boolean) {
        override fun toString() = "VisibleChanged(visible=$visible, allowAutoRefresh=$allowed)"
    }

    data class Selected(val now: Boolean, val byHand: Boolean)

    private fun decide(target: MethodRef, vararg args: Any?, on: Boolean = true): Outcome {
        val returnType = when (target.returns) {
            "void" -> Void.TYPE
            "long" -> Long::class.javaPrimitiveType!!
            else -> Any::class.java
        }
        val config = Config(Features.all).apply { reload(flags(Features.HOME_AUTO_REFRESH to on), "test") }
        val router = Router(Features.all, config, RecordingLogger())
        return router.decide(target, Call(args.asList(), returnType, List(args.size) { Any::class.java }))
    }

    @Test
    fun recommendAndPopularStayWhenSwitchedOn() {
        assertEquals(Outcome.Return(null), decide(AutoRefresh.recommend, "AUTO_BACK_FROM_BACKGROUND"))
        assertEquals("the back key", Outcome.Return(Unit), decide(AutoRefresh.recommendBack, Unit))
        for (page in listOf(AutoRefresh.hotInterval, AutoRefresh.newHotInterval)) assertEquals("never due", Outcome.Return(-1L), decide(page))
    }

    @Test
    fun theOldLivePageStaysButTheListOfALiveAreaIsNotTheHomePage() {
        assertEquals(Outcome.Return(null), decide(AutoRefresh.live, Callback(LiveHomeFragment(), 2)))
        assertEquals(Outcome.Proceed, decide(AutoRefresh.live, Callback("a live area", 2)))
        assertEquals(Outcome.Proceed, decide(AutoRefresh.live, Callback(null, 2)))
        assertEquals("the ranking", Outcome.Return(Unit), decide(AutoRefresh.liveRank, Unit))
    }

    @Test
    fun theLivePageWithOneVideoPerRowStartsNoTimer() {
        assertEquals(Outcome.Return(null), decide(AutoRefresh.liveVideos))
        assertEquals("switched off", Outcome.Proceed, decide(AutoRefresh.liveVideos, on = false))
    }

    @Test
    fun theNewLivePageHearsThatItShowsButMayNotRefresh() {
        assertEquals(Outcome.Rewrite(listOf(Shown(visible = true, allowed = false))), decide(AutoRefresh.newLive, Shown(visible = true, allowed = true)))
        for (event in listOf(Shown(visible = false, allowed = true), Selected(now = true, byHand = true))) {
            assertEquals(Outcome.Proceed, decide(AutoRefresh.newLive, event))
        }
    }

    @Test
    fun theNewLivePageIsLookedForOnlyInVersionsThatHaveIt() {
        fun targets(host: Long) = Router(Features.all, Config(Features.all), RecordingLogger(), host).methodTargets
        for (host in listOf(9_210_300L, 9_220_300L, 9_230_300L)) assertEquals("$host", false, AutoRefresh.newLive in targets(host))
        for (host in listOf(9_240_300L, 9_260_300L)) assertEquals("$host", true, AutoRefresh.newLive in targets(host))
    }

    @Test
    fun bilibiliDecidesWhenSwitchedOff() {
        val calls = mapOf(
            AutoRefresh.recommend to "AUTO_BACK_FROM_BACKGROUND",
            AutoRefresh.recommendBack to Unit,
            AutoRefresh.live to Callback(LiveHomeFragment(), 2),
            AutoRefresh.liveRank to Unit,
            AutoRefresh.newLive to Shown(visible = true, allowed = true),
        )
        for ((target, arg) in calls) assertEquals(target.id, Outcome.Proceed, decide(target, arg, on = false))
        for (page in listOf(AutoRefresh.hotInterval, AutoRefresh.newHotInterval)) assertEquals(Outcome.Proceed, decide(page, on = false))
    }
}
