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

    private fun controller(initial: Set<String> = emptySet()) = MineEditorController(snapshot, initial)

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
        assertEquals(listOf(Write.Text(Features.MINE_PURIFY_HIDDEN, MineTargets.encode(c.hidden))), minimal.writes)
        assertNull("the same preset again changes nothing", c.minimal())
        val restore = c.restoreAll()!!
        assertTrue(c.hidden.isEmpty())
        assertEquals(listOf(Write.Text(Features.MINE_PURIFY_HIDDEN, "")), restore.writes)
        assertNull(c.restoreAll())
    }

    @Test
    fun aSectionBulkToggleHidesAllItsHideableItemsThenShowsThemAgain() {
        val c = controller()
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
    fun aRefusedSaveGoesBackToTheLastSavedSetOnlyWhenItIsTheNewestEdit() {
        val c = controller()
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
        val c = controller()
        val a = c.toggle(offline)!!
        val b = c.toggle(history)!!
        assertFalse(c.textRefused(a))
        assertTrue(c.textRefused(b))
        assertTrue("the config never changed", c.hidden.isEmpty())
        assertTrue(c.saved.isEmpty())
    }

    @Test
    fun aRefusedEditBetweenSavedOnesIsIgnoredAndTheLastSavedSetWins() {
        val c = controller(setOf(history))
        val a = c.toggle(offline)!!
        val b = c.toggle("item:bilibili://podcast")!!
        assertFalse(c.textRefused(a))
        c.textSaved(b)
        assertEquals(setOf(history, offline, "item:bilibili://podcast"), c.saved)
        assertEquals(c.saved, c.hidden)
    }
}
