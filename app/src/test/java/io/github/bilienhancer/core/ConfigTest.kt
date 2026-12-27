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

    private val grades = ModesSetting(
        "grades",
        "分级",
        listOf(ChoiceOption("a", "甲"), ChoiceOption("b", "乙"), ChoiceOption("c", "丙")),
        listOf(ChoiceOption("hi", "高"), ChoiceOption("lo", "低")),
        mapOf("a" to "hi", "b" to "lo", "c" to "lo"),
    )
    private val gradeFeature = Feature("grade_feature", "t", "s", Category.HOME, defaultOn = false, setting = grades)

    @Test
    fun aModesSettingRefusesKeysItCannotStoreAndDefaultsThatDoNotCoverTheItems() {
        val items = listOf(ChoiceOption("a", "甲"), ChoiceOption("b", "乙"))
        val modes = listOf(ChoiceOption("hi", "高"), ChoiceOption("lo", "低"))
        val defaults = mapOf("a" to "hi", "b" to "lo")
        ModesSetting("k", "t", items, modes, defaults)
        assertThrows(IllegalArgumentException::class.java) { ModesSetting("k", "t", emptyList(), modes, defaults) }
        assertThrows(IllegalArgumentException::class.java) { ModesSetting("k", "t", items, emptyList(), defaults) }
        assertThrows(IllegalArgumentException::class.java) { ModesSetting("k", "t", listOf(ChoiceOption("a,b", "x")), modes, mapOf("a,b" to "hi")) }
        assertThrows(IllegalArgumentException::class.java) { ModesSetting("k", "t", listOf(ChoiceOption("a=b", "x")), modes, mapOf("a=b" to "hi")) }
        assertThrows(IllegalArgumentException::class.java) { ModesSetting("k", "t", listOf(ChoiceOption(" ", "x")), modes, mapOf(" " to "hi")) }
        assertThrows(IllegalArgumentException::class.java) { ModesSetting("k", "t", items + ChoiceOption("a", "again"), modes, defaults) }
        assertThrows(IllegalArgumentException::class.java) { ModesSetting("k", "t", items, modes + ChoiceOption("hi", "again"), defaults) }
        assertThrows(IllegalArgumentException::class.java) { ModesSetting("k", "t", items, listOf(ChoiceOption("h=i", "高")), mapOf("a" to "h=i", "b" to "h=i")) }
        assertThrows(IllegalArgumentException::class.java) { ModesSetting("k", "t", items, modes, mapOf("a" to "hi")) }
        assertThrows(IllegalArgumentException::class.java) { ModesSetting("k", "t", items, modes, mapOf("a" to "hi", "b" to "mid")) }
    }

    @Test
    fun aModesSettingParsesEncodesAndReloadsInItemOrderWithDefaultsForWhatIsMissingOrInvalid() {
        assertEquals(mapOf("a" to "hi", "b" to "lo", "c" to "lo"), grades.value)
        assertEquals(mapOf("a" to "hi", "b" to "lo", "c" to "lo"), grades.parse(null))
        assertEquals(mapOf("a" to "hi", "b" to "lo", "c" to "lo"), grades.parse("  "))
        assertEquals(mapOf("a" to "lo", "b" to "hi", "c" to "lo"), grades.parse(" c = lo , b=hi,a=lo ,zz=hi"))
        assertEquals(listOf("a", "b", "c"), grades.parse("c=lo,b=hi,a=lo").keys.toList())
        assertEquals(mapOf("a" to "hi", "b" to "lo", "c" to "lo"), grades.parse("a=mid,b,c=,=hi,zz=hi"))
        assertEquals("a=lo,b=lo,c=hi", grades.encode(mapOf("c" to "hi", "a" to "lo", "zz" to "hi")))
        assertEquals("a=hi,b=lo,c=lo", grades.encode(emptyMap()))
        assertEquals("a=hi,b=lo,c=lo", grades.encode(mapOf("a" to "mid")))
        val chosen = mapOf("a" to "lo", "b" to "hi", "c" to "lo")
        assertEquals(chosen, grades.parse(grades.encode(chosen)))

        val config = Config(listOf(gradeFeature))
        var calls = 0
        config.subscribe { calls++ }
        assertTrue(config.reload(flags(strings = mapOf("grades" to "c=hi, a=lo"))))
        assertEquals(mapOf("a" to "lo", "b" to "lo", "c" to "hi"), grades.value)
        assertEquals(1, calls)
        assertFalse("reordered, padded or unknown entries do not trigger reload", config.reload(flags(strings = mapOf("grades" to "b=lo,c=hi,zz=hi, a = lo"))))
        assertEquals(1, calls)
        assertTrue(config.reload(flags()))
        assertEquals(mapOf("a" to "hi", "b" to "lo", "c" to "lo"), grades.value)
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

    @Test
    fun whatBilibiliStartedWithCoversSettingsAndIsNotMovedByLaterChanges() {
        fun stamps(on: Boolean, tabs: String) =
            restartStamps(Features.all, flags(mapOf(Features.HIDE_BOTTOM_BAR to on), strings = mapOf("hide_bottom_tabs" to tabs)))[Features.HIDE_BOTTOM_BAR]
        assertTrue(setOf(stamps(true, "home"), stamps(true, "publish"), stamps(false, "home")).size == 3)
        assertEquals("a setting of a feature that is off changes nothing", stamps(false, "home"), stamps(false, "publish"))

        fun gap(stored: Int) =
            restartStamps(Features.all, flags(mapOf(Features.FLOATING_CARDS to true), ints = mapOf("floating_cards_gap" to stored)))[Features.FLOATING_CARDS]
        assertEquals("a number that is no longer offered counts as the default", gap(cardGap.default), gap(11))
        assertTrue(gap(cardGap.default) != gap(20))

        val config = Config(Features.all)
        assertEquals(null, config.startedWith)
        config.reload(flags(Features.SPLASH_AD to true))
        config.reload(flags(Features.SPLASH_AD to false))
        assertEquals("on", config.startedWith!![Features.SPLASH_AD])
    }
}
