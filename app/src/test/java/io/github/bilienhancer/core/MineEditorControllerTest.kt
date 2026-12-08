package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MineEditorControllerTest {
    private val snapshot = MineSnapshot.defaultTemplate()
    private val offline = "item:bilibili://main/drawer/offline"
    private val history = "item:bilibili://main/drawer/history"

    private fun controller(initial: Set<String> = emptySet(), featureOn: Boolean = false) = MineEditorController(snapshot, initial, featureOn)

    @Test
    fun aToggleHidesTheTokenAndSavesTheSetAlongWithTurningTheFeatureOn() {
        val c = controller()
        val change = c.toggle(offline)!!
        assertEquals(setOf(offline), c.hidden)
        assertEquals(listOf(Write.Text(Features.MINE_PURIFY_HIDDEN, offline), Write.Flag(Features.MINE_PURIFY, true)), change.writes)
    }

    @Test
    fun theFeatureIsNotTurnedOnTwiceOrWhenItIsAlreadyOn() {
        val on = controller(featureOn = true)
        assertEquals(listOf(Write.Text(Features.MINE_PURIFY_HIDDEN, offline)), on.toggle(offline)!!.writes)
        val off = controller()
        off.toggle(offline)
        val second = off.toggle(history)!!
        assertEquals(listOf(Write.Text(Features.MINE_PURIFY_HIDDEN, "$offline\n$history")), second.writes)
    }

    @Test
    fun showingTheLastHiddenItemSavesAnEmptySetAndLeavesTheFeatureAlone() {
        val c = controller(setOf(offline), featureOn = false)
        val change = c.toggle(offline)!!
        assertEquals(listOf(Write.Text(Features.MINE_PURIFY_HIDDEN, "")), change.writes)
        assertTrue(c.hidden.isEmpty())
    }

    @Test
    fun protectedAndUnknownTokensNeverChangeTheSet() {
        val c = controller()
        assertNull(c.toggle("item:${SettingsPoints.MINE_PREFERENCE_URI}"))
        assertNull(c.toggle("item:${SettingsPoints.MINE_ENTRY_URI}"))
        assertNull(c.toggle("block:nope"))
        assertTrue(c.hidden.isEmpty())
        assertTrue(controller(setOf("item:${SettingsPoints.MINE_PREFERENCE_URI}")).hidden.isEmpty())
    }

    @Test
    fun minimalHidesWhatThePresetSaysAndRestoreAllEmptiesTheSet() {
        val c = controller()
        val minimal = c.minimal()!!
        assertEquals(MinePurifyPreset.minimalTokens(snapshot), c.hidden)
        assertTrue(minimal.enablesFeature)
        assertNull("the same preset again changes nothing", c.minimal())
        val restore = c.restoreAll()!!
        assertTrue(c.hidden.isEmpty())
        assertEquals(listOf(Write.Text(Features.MINE_PURIFY_HIDDEN, "")), restore.writes)
        assertNull(c.restoreAll())
    }

    @Test
    fun aSectionBulkToggleHidesAllItsHideableItemsThenShowsThemAgain() {
        val c = controller(featureOn = true)
        val title = c.blocks().filterIsInstance<MineCanvasBlock.Rows>().single().title!!
        c.bulk(title)
        assertEquals(title.tokens, c.hidden)
        assertFalse(c.hidden.any { MineTargets.isProtectedToken(it) })
        val after = c.blocks().filterIsInstance<MineCanvasBlock.Rows>().single().title!!
        assertTrue(after.allHidden)
        c.bulk(after)
        assertTrue(c.hidden.isEmpty())
    }

    @Test
    fun theViewFollowsThePreviewFlagAndTheSet() {
        val c = controller(setOf(MineBlock.VIP_BANNER.token))
        assertTrue(c.blocks().filterIsInstance<MineCanvasBlock.VipBanner>().single().marked)
        c.preview = true
        assertTrue(c.blocks().filterIsInstance<MineCanvasBlock.VipBanner>().isEmpty())
    }

    @Test
    fun aRefusedSaveGoesBackToTheLastSavedSetOnlyWhenItIsTheNewestEdit() {
        val c = controller(featureOn = true)
        val first = c.toggle(offline)!!
        assertTrue(c.textRefused(first))
        assertTrue(c.hidden.isEmpty())

        val a = c.toggle(offline)!!
        val b = c.toggle(history)!!
        c.textSaved(a)
        assertEquals(setOf(offline), c.saved)
        assertFalse("a later edit already holds the whole set", c.textRefused(a))
        assertEquals(setOf(offline, history), c.hidden)
        assertTrue(c.textRefused(b))
        assertEquals(setOf(offline), c.hidden)
    }

    @Test
    fun whenEveryEditIsRefusedTheEditorEndsWhereTheConfigIs() {
        val c = controller(featureOn = true)
        val a = c.toggle(offline)!!
        val b = c.toggle(history)!!
        assertFalse(c.textRefused(a))
        assertTrue(c.textRefused(b))
        assertTrue("the config never changed", c.hidden.isEmpty())
        assertTrue(c.saved.isEmpty())
    }

    @Test
    fun anEditRefusedBeforeLaterEditsAreSavedLeavesTheSetTheLaterEditsCarry() {
        val c = controller(featureOn = true)
        val on = c.toggle(offline)!!
        val off = c.toggle(offline)!!
        val again = c.toggle(offline)!!
        assertFalse(c.textRefused(on))
        c.textSaved(off)
        c.textSaved(again)
        assertEquals(setOf(offline), c.hidden)
        assertEquals(setOf(offline), c.saved)
    }

    @Test
    fun aRefusedEditBetweenSavedOnesIsIgnoredAndTheLastSavedSetWins() {
        val c = controller(setOf(history), featureOn = true)
        val a = c.toggle(offline)!!
        val b = c.toggle("item:bilibili://podcast")!!
        assertFalse(c.textRefused(a))
        c.textSaved(b)
        assertEquals(setOf(history, offline, "item:bilibili://podcast"), c.saved)
        assertEquals(c.saved, c.hidden)
    }

    @Test
    fun aRefusedFeatureSwitchMakesTheNextEditAskAgain() {
        val c = controller()
        val first = c.toggle(offline)!!
        assertTrue(first.enablesFeature)
        assertFalse(c.toggle(history)!!.enablesFeature)
        c.flagRefused(first)
        assertTrue(c.toggle("item:bilibili://podcast")!!.enablesFeature)
    }

    @Test
    fun aLateRefusalOfAnOlderFeatureSwitchDoesNotUndoANewerOne() {
        val c = controller()
        val first = c.toggle(offline)!!
        c.flagRefused(first)
        val second = c.toggle(history)!!
        assertTrue(second.enablesFeature)
        c.flagRefused(first)
        assertFalse("the newer switch is still on its way", c.toggle("item:bilibili://podcast")!!.enablesFeature)
    }

    @Test
    fun aSavedFeatureSwitchIsNotAskedAgain() {
        val c = controller()
        val first = c.toggle(offline)!!
        c.flagSaved(first)
        c.flagRefused(first)
        assertFalse(c.toggle(history)!!.enablesFeature)
    }

    @Test
    fun theSummaryCountsTheHiddenItems() {
        val c = controller()
        assertEquals("未隐藏任何模块", c.summary)
        c.toggle(offline)
        assertEquals("已隐藏 1 项", c.summary)
    }

    @Test
    fun aNewSnapshotChangesWhatIsDrawnAndLeavesTheHiddenSetAlone() {
        val c = controller(setOf(offline))
        val captured = snapshot.copy(capturedAt = 7L, hasVipBanner = false)
        c.useSnapshot(captured)
        assertEquals(captured, c.snapshot)
        assertEquals(setOf(offline), c.hidden)
        assertEquals(MineLayout.of(captured, setOf(offline), preview = false), c.blocks())
    }

    @Test
    fun aFeatureSwitchOutsideTheEditorDecidesWhetherTheNextEditTurnsItOn() {
        val c = controller(featureOn = false)
        c.toggle(offline)
        c.featureSwitched(false)
        assertTrue("an earlier edit's flag no longer counts", c.toggle(history)!!.enablesFeature)
        c.featureSwitched(true)
        assertFalse(c.toggle(offline)!!.enablesFeature)
    }
}
