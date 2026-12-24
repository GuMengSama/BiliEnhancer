package io.github.bilienhancer.core

import com.bilibili.ship.theseus.ogv.endpage.OgvPlayerEndPageHalfFunctionWidget
import com.bilibili.ship.theseus.ugc.endpage.UGCHalfScreenEndPageWidget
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
    fun theHalfScopeLeavesTheFullscreenPageAlone() {
        val widget = UGCVerticalFullScreenEndPageWidget()
        assertEquals(Outcome.Proceed, show(widget))
        assertEquals(setOf("recommend_txt", "recycler", "replay", "share"), widget.view.shown())
    }

    @Test
    fun theAllScopeKeepsTheFullscreenListEmptyWhenCardsArriveLate() {
        scope.value = scope.values.last
        val widget = UGCVerticalFullScreenEndPageWidget()
        show(widget)
        assertEquals(setOf("replay", "share"), widget.view.shown())
        widget.list.cardsArrive()
        assertFalse(widget.list.showsCards)
    }

    @Test
    fun otherWidgetsAreLeftAlone() {
        scope.value = scope.values.last
        assertEquals(Outcome.Proceed, show(Any()))
        assertEquals(Outcome.Proceed, show(null))
    }
}
