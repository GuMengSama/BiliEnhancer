package io.github.bilienhancer.core

import com.bilibili.story.page.PageController
import kotlin.coroutines.Continuation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** The fakes carry the host's kept class names; their members have the shapes the rules look for, under other names. */
class RewardAdTest {
    private val router = Config(listOf(rewardAd)).let { config ->
        config.reload(flags(Features.REWARD_AD to true))
        Router(listOf(rewardAd), config, RecordingLogger())
    }

    private fun status() =
        router.featureStatuses(installedPoints(*rewardAd.rules.map { (it as Rule.Method).target }.toTypedArray())).single().status

    private fun after(ref: MethodRef, receiver: Any, arg: Any, type: Class<*> = arg.javaClass) {
        val outcome = router.decide(ref, Call(listOf(arg), Void.TYPE, listOf(type), receiver = receiver))
        if (outcome is Outcome.After) outcome.action() else assertSame(Outcome.Proceed, outcome)
    }

    interface Handle {
        fun getId(): String
    }

    private class Slot(private val id: String) : Handle {
        override fun getId() = id
    }

    class TargetAccessReady(private val slot: Handle) {
        fun getHandle(): Handle = slot
    }

    class RewardEarned(private val slot: Handle) {
        fun getHandle(): Handle = slot
    }

    class StoryViewPagerWrapper(private var at: Int) {
        fun getCurrentItem() = at

        fun setCurrentItem(@Suppress("UNUSED_PARAMETER") item: Int): Unit = error("changes the index without scrolling")

        fun b(item: Int, smooth: Boolean) {
            check(smooth)
            at = item
        }
    }

    class StoryPagerPlayer(val a: StoryViewPagerWrapper)

    private class Vertical(@Suppress("unused") val a: StoryPagerPlayer, @Suppress("unused") var b: String?)

    private fun pageAfter(event: Any, shown: String?): Int {
        val pager = StoryViewPagerWrapper(4)
        after(EPISODE_EVENT, Vertical(StoryPagerPlayer(pager), shown), event)
        return pager.getCurrentItem()
    }

    @Test
    fun theVerticalFeedMovesOnFromTheAdItUnlockedAndFromNothingElse() {
        assertEquals(5, pageAfter(TargetAccessReady(Slot("ad-1")), shown = "ad-1"))
        assertEquals(4, pageAfter(TargetAccessReady(Slot("ad-1")), shown = "ad-2"))
        assertEquals(4, pageAfter(TargetAccessReady(Slot("ad-1")), shown = null))
        assertEquals(4, pageAfter(RewardEarned(Slot("ad-1")), shown = "ad-1"))
    }

    enum class EffectiveSource { MANUAL, COUNTDOWN }

    open class Intent {
        object Resumed : Intent() {
            override fun toString() = "PageResume"
        }

        object Paused : Intent() {
            override fun toString() = "PagePause"
        }

        class Rewarded(val source: EffectiveSource) : Intent()
    }

    class Model {
        val received = ArrayList<Intent>()

        fun a(intent: Intent) {
            received.add(intent)
        }
    }

    @Test
    fun aComposeAdOnScreenIsRewardedAsItsCountdownWouldButNotYetCounted() {
        val model = Model()

        after(COMPOSE_INTENT, model, Intent.Paused, Intent::class.java)
        assertEquals(emptyList<Intent>(), model.received)
        after(COMPOSE_INTENT, model, Intent.Resumed, Intent::class.java)

        assertEquals(listOf(EffectiveSource.COUNTDOWN), model.received.map { (it as Intent.Rewarded).source })
        assertEquals(HookStatus.Active(0), status())
    }

    enum class SeasonIaaState { REWARDING, REWARDED, RECOVERY_FAILED }

    data class ItemId(val feed: String, val item: String)

    private class Placement(private val state: SeasonIaaState, @Suppress("unused") val a: ItemId) {
        @Suppress("unused")
        fun b(): SeasonIaaState = state
    }

    private class BarePlacement(@Suppress("unused") val a: ItemId, @Suppress("unused") @JvmField var b: SeasonIaaState)

    class Page(@Suppress("unused") val a: Long, private val current: Long) {
        val moved = ArrayList<ItemId>()

        fun b(item: ItemId, generation: Long, removes: Boolean, @Suppress("UNUSED_PARAMETER") caller: Continuation<Boolean>): Any {
            if (generation == current && !removes) moved.add(item)
            return true
        }
    }

    class StorySeasonIaaService(@Suppress("unused") val a: Any)

    class StorySeasonIaaCoordinator(@Suppress("unused") val a: StorySeasonIaaService)

    private class Recover(@Suppress("unused") val a: Any, @Suppress("unused") val b: StorySeasonIaaCoordinator)

    private enum class Suspended { COROUTINE_SUSPENDED }

    private fun movedAfter(state: SeasonIaaState, result: Any = Unit): List<ItemId> {
        val page = Page(a = 7L, current = 31L)
        recover(Placement(state, AD), page, result)
        return page.moved
    }

    private fun recover(placement: Any, page: Any, result: Any = Unit) {
        val recover = Recover(placement, StorySeasonIaaCoordinator(StorySeasonIaaService(page)))
        val outcome = router.decide(KMP_RECOVER, Call(listOf(Unit), Any::class.java, listOf(Any::class.java), receiver = recover))
        assertSame(result, (outcome as Outcome.Transform).result(result))
    }

    @Test
    fun theKmpFeedMovesOnAndCountsOnlyOnceTheEpisodeIsUnlocked() {
        assertEquals(emptyList<ItemId>(), movedAfter(SeasonIaaState.REWARDED, Suspended.COROUTINE_SUSPENDED))
        assertEquals(emptyList<ItemId>(), movedAfter(SeasonIaaState.REWARDING))
        assertEquals(emptyList<ItemId>(), movedAfter(SeasonIaaState.RECOVERY_FAILED))
        assertEquals(HookStatus.Active(0), status())

        assertEquals(listOf(AD), movedAfter(SeasonIaaState.REWARDED))
        assertEquals(HookStatus.Active(1), status())
    }

    @Test
    fun aPlacementWithoutAGetterIsReadFromItsField() {
        val page = Page(a = 7L, current = 31L)

        recover(BarePlacement(AD, SeasonIaaState.REWARDING), page)
        assertEquals(emptyList<ItemId>(), page.moved)
        recover(BarePlacement(AD, SeasonIaaState.REWARDED), page)

        assertEquals(listOf(AD), page.moved)
        assertEquals(HookStatus.Active(1), status())
    }

    @Test
    fun aRequestWhoseContinuationR8NarrowedStillMovesTheFeed() {
        val page = PageController(7L, 31L, false)

        recover(Placement(SeasonIaaState.REWARDED, AD), page)

        assertEquals(listOf(AD), page.moved)
        assertEquals(listOf(7L, 31L), page.started)
    }

    @Test
    fun aNarrowedRequestThatHadToWaitRunsOnceAndOnlyToItsEnd() {
        val page = PageController(7L, 31L, true)

        recover(Placement(SeasonIaaState.REWARDED, AD), page)
        assertEquals(emptyList<ItemId>(), page.moved)
        page.unlock()

        assertEquals(listOf(AD), page.moved)
        assertEquals(listOf(7L, 31L), page.started)
    }

    @Test
    fun aVerticalFeedOfAnotherShapeLeavesTheFeatureOn() {
        after(EPISODE_EVENT, Any(), TargetAccessReady(Slot("ad-1")))
        after(COMPOSE_INTENT, Any(), Intent.Resumed, Intent::class.java)

        assertEquals(HookStatus.Active(0), status())
    }

    private companion object {
        val AD = ItemId("sub", "ad-1")
    }
}
