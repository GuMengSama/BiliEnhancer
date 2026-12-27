package io.github.bilienhancer.core

import com.bilibili.ship.theseus.ogv.endpage.OgvPlayerEndPageFullScreenFunctionWidget
import com.bilibili.ship.theseus.ogv.endpage.OgvPlayerEndPageHalfFunctionWidget
import com.bilibili.ship.theseus.ogv.endpage.OgvPlayerEndPageVerticalFullScreenFunctionWidget
import com.bilibili.ship.theseus.ugc.endpage.UGCHalfScreenEndPageWidget
import com.bilibili.ship.theseus.ugc.endpage.UGCHorizontalFullScreenEndPageWidget
import com.bilibili.ship.theseus.ugc.endpage.UGCVerticalFullScreenEndPageWidget
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class EndPageTest {
    private val scope = endPage.setting as IntSetting

    @After
    fun reset() {
        scope.value = scope.default
    }

    private fun fullscreenPages() = listOf(
        UGCHorizontalFullScreenEndPageWidget(),
        UGCVerticalFullScreenEndPageWidget(),
        OgvPlayerEndPageFullScreenFunctionWidget(),
        OgvPlayerEndPageVerticalFullScreenFunctionWidget(),
    )

    private fun show(widget: Any?): Outcome {
        val outcome = endPage.rules.filterIsInstance<Rule.Method>().first().decide(Call(listOf("configuration"), Void.TYPE, receiver = widget))
        (outcome as? Outcome.After)?.action?.invoke()
        return outcome
    }

    @Test
    fun theHalfScreenPagesKeepOnlyTheirButtons() {
        val video = UGCHalfScreenEndPageWidget()
        val bangumi = OgvPlayerEndPageHalfFunctionWidget()
        show(video)
        show(bangumi)
        assertEquals(setOf("replay", "share"), video.view.shown())
        assertEquals(setOf("next_ep_TV", "replay", "share", "share_text"), bangumi.view.shown())
    }

    @Test
    fun theHalfScopeLeavesTheFullscreenPagesAlone() {
        for (widget in fullscreenPages()) {
            val before = widget.view.shown()
            assertEquals(Outcome.Proceed, show(widget))
            assertEquals(before, widget.view.shown())
        }
    }

    @Test
    fun theAllScopeKeepsTheFullscreenListsEmptyWhenCardsArriveLate() {
        scope.value = scope.values.last()
        for (widget in fullscreenPages()) {
            show(widget)
            assertEquals(widget.javaClass.name, setOf("replay", "share"), widget.view.shown())
            widget.list.cardsArrive()
            assertFalse(widget.javaClass.name, widget.list.showsCards)
        }
    }

    @Test
    fun otherWidgetsAreLeftAlone() {
        scope.value = scope.values.last()
        assertEquals(Outcome.Proceed, show(Any()))
        assertEquals(Outcome.Proceed, show(null))
    }

    private enum class Scene { HALF_SCREEN, HORIZONTAL_FULLSCREEN, VERTICAL_FULLSCREEN }
    private enum class Layout { Half, LandscapeFull, PortraitFull }

    private val config = Config(listOf(endPage)).apply { reload(flags(Features.END_PAGE to true)) }
    private val router = Router(listOf(endPage), config, RecordingLogger())

    private fun ask(ref: MethodRef, vararg args: Any?) = router.decide(
        ref, Call(args.toList(), Any::class.java, args.map { Any::class.java }, javaClass.classLoader!!, javaClass, Any()),
    )

    private fun state(scene: Any?, title: Any = "相关推荐", cards: Any? = listOf("video", "ad"), first: Any? = "video", countdown: Any? = "5s") =
        arrayOf(scene, "size", "layout", title, "back", cards, true, true, first, "actions", "author", "charge", false, 0f, 0f, countdown)

    private fun compose(scene: Any?, first: String = "video") = ask(NewPage.endState, *state(scene, first = first))

    /** Half screen, the host leaves its lower buttons out only while it is told of a countdown. */
    private fun bare(scene: Any) = Outcome.Rewrite(
        state(scene, title = "", cards = emptyList<Any>(), countdown = if (scene == Scene.HALF_SCREEN) "5s" else null).toList(),
    )

    private val countdowns = listOf(NewPage.endCountdown, NewPage.oldEndCountdown)

    @Test
    fun aComposedEndScreenLosesItsCardsAndCountdownInTheScopeOnly() {
        for (all in listOf(false, true)) {
            scope.value = if (all) scope.values.last() else scope.values.first()
            for (scene in Scene.entries) {
                val hidden = all || scene == Scene.HALF_SCREEN
                assertEquals("$scene $all", if (hidden) bare(scene) else Outcome.Proceed, compose(scene))
                for (ref in countdowns) assertEquals("$scene $all", if (hidden) Outcome.Return(false) else Outcome.Proceed, ask(ref))
            }
        }
    }

    @Test
    fun aCountdownWithoutCardsIsTakenOffToo() {
        scope.value = scope.values.last()
        val args = state(Scene.VERTICAL_FULLSCREEN, cards = emptyList<Any>(), first = null)
        val left = (ask(NewPage.endState, *args) as Outcome.Rewrite).args
        assertEquals(null, left.last())
    }

    @Test
    fun aComposedEndScreenIsCountedOnce() {
        fun count(first: String) = Blocked.tally {
            val rule = endPage.rules.filterIsInstance<Rule.Method>().first { it.target == NewPage.endState }
            rule.decide(Call(state(Scene.HALF_SCREEN, first = first).toList(), Void.TYPE))
        }.second
        assertEquals(listOf(1L, 0L, 1L), listOf(count("one"), count("one"), count("two")))
    }

    @Test
    fun aBangumisEndScreenLosesItsCardsInTheScopeOnly() {
        for (all in listOf(false, true)) {
            scope.value = if (all) scope.values.last() else scope.values.first()
            for (layout in Layout.entries) {
                ask(NewPage.bangumiEnd, layout, "continuation")
                // The coroutine goes on without its layout.
                ask(NewPage.bangumiEnd, null, "continuation")
                val cards = ask(NewPage.bangumiEndCards)
                if (all || layout == Layout.Half) {
                    // The host casts them.
                    assertEquals("$layout $all", ArrayList<Any>(), (cards as Outcome.Return).value as ArrayList<*>)
                } else {
                    assertEquals("$layout $all", Outcome.Proceed, cards)
                }
            }
        }
    }

    @Test
    fun anUnknownComposedStateLeavesTheOldPageCovered() {
        assertEquals(Outcome.Proceed, compose("a scene of another kind"))
        assertEquals(Outcome.Proceed, compose(null))
        ask(NewPage.bangumiEnd, "a layout of another kind", "continuation")
        assertEquals(bare(Scene.HALF_SCREEN), compose(Scene.HALF_SCREEN))
    }
}
