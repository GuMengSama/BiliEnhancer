package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MineEditorControllerTest {
    private val snapshot = MineSnapshot.defaultTemplate()
    private val offline = "item:bilibili://main/drawer/offline"
    private val history = "item:bilibili://main/drawer/history"

    private fun controller(initial: Set<String> = emptySet()) = MineEditorController(snapshot, initial)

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
    fun aRefusedEditBetweenSavedOnesIsIgnoredAndTheLastSavedSetWins() {
        val c = controller(setOf(history))
        val a = c.toggle(offline)!!
        val b = c.toggle("item:bilibili://podcast")!!
        assertFalse(c.textRefused(a))
        c.textSaved(b)
        assertEquals(setOf(history, offline, "item:bilibili://podcast"), c.saved)
        assertEquals(c.saved, c.hidden)
    }

    @Test
    fun togglingReReadsCurrentHiddenSetAndChangesOnlyTheTappedToken() {
        var external = emptySet<String>()
        val c = MineEditorController(snapshot, external, readCurrent = { external })

        // Module app hides vip while the editor stays open.
        external = setOf(MineBlock.VIP_BANNER.token)
        val hideOffline = c.toggle(offline)!!
        assertEquals(setOf(MineBlock.VIP_BANNER.token, offline), hideOffline.after)
        assertEquals(setOf(MineBlock.VIP_BANNER.token), c.saved)

        // Rapid second tap before the first write settles keeps both edits.
        val hideHistory = c.toggle(history)!!
        assertEquals(setOf(MineBlock.VIP_BANNER.token, offline, history), hideHistory.after)
        c.textSaved(hideOffline)
        c.textSaved(hideHistory)

        // Module app unhides offline; tapping history (shown hidden) removes only history.
        external = setOf(MineBlock.VIP_BANNER.token, history)
        val unhideHistory = c.toggle(history)!!
        assertEquals(setOf(MineBlock.VIP_BANNER.token), unhideHistory.after)
        assertTrue(c.textRefused(unhideHistory))
        assertEquals("refusal rolls back to the refreshed set", setOf(MineBlock.VIP_BANNER.token, history), c.hidden)
    }

    @Test
    fun anOlderSetReadRightAfterASaveIsNotNewsButOneReadLaterIsAnEditMadeElsewhere() {
        var config = emptySet<String>()
        var now = 0L
        val c = MineEditorController(snapshot, config, readCurrent = { config }, nowMs = { now })
        val first = c.toggle(offline)!!
        val second = c.toggle(history)!!
        c.textSaved(first)
        c.textSaved(second)

        assertFalse("the config has not caught up", c.refresh())
        config = setOf(offline)
        assertFalse("the config is one write behind", c.refresh())
        assertEquals(setOf(offline, history), c.hidden)

        config = emptySet()
        now += 60_000
        assertTrue("the module app showed both again", c.refresh())
        assertTrue(c.hidden.isEmpty())
    }
}
