package io.github.bilipure.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigTest {
    private val features = listOf(
        Feature("on", "t", "s", Category.AD, defaultOn = true),
        Feature("off", "t", "s", Category.AD, defaultOn = false),
    )

    @Test
    fun startsWithDefaults() {
        val config = Config(features)
        assertTrue(config.isEnabled("on"))
        assertFalse(config.isEnabled("off"))
        assertFalse(config.isEnabled("unknown"))
        assertEquals("defaults", config.source)
    }

    @Test
    fun reloadReadsEveryKeyWithItsDefault() {
        val config = Config(features)
        assertTrue(config.reload(flags("on" to false, "off" to true)))
        assertFalse(config.isEnabled("on"))
        assertTrue(config.isEnabled("off"))
        assertEquals("remote", config.source)
        // A key missing from the prefs falls back to its default.
        config.reload(flags())
        assertTrue(config.isEnabled("on"))
        assertFalse(config.isEnabled("off"))
    }

    @Test
    fun listenersRunOnlyWhenTheSnapshotChanges() {
        val config = Config(features)
        var calls = 0
        config.subscribe { calls++ }
        assertFalse(config.reload(flags()))
        assertEquals(0, calls)
        assertTrue(config.reload(flags("off" to true)))
        assertEquals(1, calls)
        assertFalse(config.reload(flags("off" to true)))
        assertEquals(1, calls)
    }

    @Test
    fun fallbackRecordsWhyAndKeepsDefaults() {
        val config = Config(features)
        config.useDefaults("no channel")
        assertEquals("defaults (no channel)", config.source)
        assertTrue(config.isEnabled("on"))
    }
}
