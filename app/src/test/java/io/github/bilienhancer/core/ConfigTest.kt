package io.github.bilienhancer.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigTest {
    private val features = listOf(
        Feature("on", "t", "s", Category.HOME, defaultOn = true),
        Feature("off", "t", "s", Category.HOME, defaultOn = false),
    )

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

    private val setting = IntSetting("level", "t", 1..6, 3) { "Lv$it" }
    private val tuned = Feature("tuned", "t", "s", Category.COMMENTS, defaultOn = false, setting = setting)

    @After
    fun resetSetting() {
        setting.value = setting.default
        choices.value = emptySet()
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

    private val choices = MultiChoiceSetting(
        "choices",
        "多选",
        listOf(ChoiceOption("a", "甲"), ChoiceOption("b", "乙"), ChoiceOption("c", "丙")),
    )
    private val multiFeature = Feature("multi_feature", "t", "s", Category.HOME, defaultOn = false, setting = choices)

    @Test
    fun aMultiChoiceSettingParsesEncodesAndReloadsInOptionOrder() {
        assertThrows(IllegalArgumentException::class.java) { MultiChoiceSetting("k", "t", emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { MultiChoiceSetting("k", "t", listOf(ChoiceOption("a,b", "x"))) }
        assertThrows(IllegalArgumentException::class.java) { MultiChoiceSetting("k", "t", listOf(ChoiceOption(" ", "x"))) }
        assertThrows(IllegalArgumentException::class.java) { MultiChoiceSetting("k", "t", listOf(ChoiceOption("a", "1"), ChoiceOption("a", "2"))) }

        assertEquals(listOf("a", "c"), choices.parse(" c , unknown , a , a ").toList())
        assertEquals(emptySet<String>(), choices.parse(null))
        assertEquals(emptySet<String>(), choices.parse("  , unknown "))
        assertEquals("a,c", choices.encode(setOf("c", "unknown", "a")))
        assertEquals("", choices.encode(emptySet()))

        val config = Config(listOf(multiFeature))
        var calls = 0
        config.subscribe { calls++ }
        assertEquals(emptySet<String>(), choices.value)
        assertTrue(config.reload(flags(strings = mapOf("choices" to "c, a"))))
        assertEquals(listOf("a", "c"), choices.value.toList())
        assertEquals(1, calls)
        assertFalse("reordered or unknown keys do not trigger reload", config.reload(flags(strings = mapOf("choices" to " a , c , bogus "))))
        assertEquals(1, calls)
        assertTrue(config.reload(flags()))
        assertEquals(emptySet<String>(), choices.value)
        assertEquals(2, calls)
    }

    @Test
    fun parseTrimsDropsBlanksAndDuplicatesAndKeepsOrder() {
        assertEquals(listOf("b", "a", "c d"), LinesSetting.parse("  b\r\n\n a \t\nb\n\u3000\nc d  \n"))
        assertEquals(listOf("A", "a"), LinesSetting.parse("A\na"))
        assertEquals(emptyList<String>(), LinesSetting.parse(null))
        assertEquals(emptyList<String>(), LinesSetting.parse(""))
        assertEquals(emptyList<String>(), LinesSetting.parse(" \n\t\n"))
    }
}
