package io.github.bilipure.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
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

    private val setting = IntSetting("level", "t", 1..6, 3) { "Lv$it" }
    private val tuned = Feature("tuned", "t", "s", Category.MISC, defaultOn = false, setting = setting)

    @After
    fun resetSetting() {
        setting.value = setting.default
    }

    @Test
    fun aSettingStartsAtItsDefaultAndReloadReadsItsKey() {
        val config = Config(listOf(tuned))
        assertEquals(3, setting.value)
        assertTrue(config.reload(flags(ints = mapOf("level" to 5))))
        assertEquals(5, setting.value)
        config.reload(flags())
        assertEquals(3, setting.value)
    }

    @Test
    fun aStoredValueOutsideTheRangeFallsBackToTheDefault() {
        val config = Config(listOf(tuned))
        config.reload(flags(ints = mapOf("level" to 5)))
        for (bad in intArrayOf(0, 7, -1, Int.MAX_VALUE)) {
            assertTrue("$bad", config.reload(flags(ints = mapOf("level" to bad))))
            assertEquals("$bad", 3, setting.value)
            assertFalse("$bad", config.reload(flags(ints = mapOf("level" to bad))))
            config.reload(flags(ints = mapOf("level" to 5)))
        }
    }

    @Test
    fun aSettingChangeAloneReturnsTrueAndRunsTheListeners() {
        val config = Config(listOf(tuned))
        var calls = 0
        config.subscribe { calls++ }
        assertFalse(config.reload(flags()))
        assertTrue(config.reload(flags(ints = mapOf("level" to 2))))
        assertEquals(1, calls)
        assertFalse(config.reload(flags(ints = mapOf("level" to 2))))
        assertEquals(1, calls)
        assertTrue(config.isEnabled("tuned").not())
    }

    @Test
    fun aFlagSourceWithoutIntsLeavesEverySettingAtItsDefault() {
        val config = Config(listOf(tuned))
        config.reload(flags(ints = mapOf("level" to 5)))
        config.reload(FlagSource { _, default -> default })
        assertEquals(3, setting.value)
    }

    @Test
    fun theDefaultMustLieInTheRange() {
        assertThrows(IllegalArgumentException::class.java) { IntSetting("k", "t", 1..6, 7) { "$it" } }
    }
}
