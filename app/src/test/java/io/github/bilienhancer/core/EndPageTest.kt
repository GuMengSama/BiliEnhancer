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
        val outcome = (endPage.rules.single() as Rule.Method).decide(Call(listOf("configuration"), Void.TYPE, receiver = widget))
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
        scope.value = scope.values.last
        for (widget in fullscreenPages()) {
            show(widget)
            assertEquals(widget.javaClass.name, setOf("replay", "share"), widget.view.shown())
            widget.list.cardsArrive()
            assertFalse(widget.javaClass.name, widget.list.showsCards)
        }
    }

    @Test
    fun otherWidgetsAreLeftAlone() {
        scope.value = scope.values.last
        assertEquals(Outcome.Proceed, show(Any()))
        assertEquals(Outcome.Proceed, show(null))
    }
}
