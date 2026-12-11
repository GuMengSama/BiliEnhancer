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
    fun anAlwaysOnFeatureIsEnabledWhateverIsStored() {
        val fixed = Feature("fixed", "t", "s", Category.MINE, alwaysOn = true)
        val config = Config(listOf(fixed))
        assertTrue(config.isEnabled("fixed"))
        config.reload(flags("fixed" to false))
        assertTrue(config.isEnabled("fixed"))
        config.reload(flags())
        assertTrue(config.isEnabled("fixed"))
    }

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
    private val tuned = Feature("tuned", "t", "s", Category.COMMENTS, defaultOn = false, setting = setting)

    @After
    fun resetSetting() {
        setting.value = setting.default
        names.value = emptyList()
        choices.value = emptySet()
        Appearance.all.forEach { it.value = it.default }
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
    fun theAppearanceSettingsAreReadByEveryConfigWhateverItsFeatures() {
        val config = Config(emptyList())
        assertEquals(SettingsStyle.HOST, Appearance.settingsStyle)
        assertTrue(config.reload(flags(ints = mapOf("settings_style" to 1, "status_card" to 1))))
        assertEquals(SettingsStyle.APP, Appearance.settingsStyle)
        assertEquals(StatusCardStyle.BENTO, StatusCardStyle.of(Appearance.STATUS_CARD.value))
        assertFalse(config.reload(flags(ints = mapOf("settings_style" to 1, "status_card" to 1))))
        assertTrue(config.reload(flags()))
        assertEquals(SettingsStyle.HOST, Appearance.settingsStyle)
    }

    @Test
    fun anAppearanceValueOutsideItsRangeFallsBackToTheDefault() {
        val config = Config(emptyList())
        config.reload(flags(ints = mapOf("settings_style" to 1)))
        for (bad in intArrayOf(-1, 2, Int.MAX_VALUE)) {
            assertTrue("$bad", config.reload(flags(ints = mapOf("settings_style" to bad))))
            assertEquals("$bad", SettingsStyle.HOST, Appearance.settingsStyle)
            config.reload(flags(ints = mapOf("settings_style" to 1)))
        }
    }

    @Test
    fun theDefaultMustLieInTheRange() {
        assertThrows(IllegalArgumentException::class.java) { IntSetting("k", "t", 1..6, 7) { "$it" } }
    }

    private val names = LinesSetting("names", "t", "h")
    private val listed = Feature("listed", "t", "s", Category.COMMENTS, defaultOn = false, setting = names)

    @Test
    fun aLinesSettingReadsItsTextThroughGetStringAndLosesItWhenTheKeyGoes() {
        val config = Config(listOf(listed))
        assertEquals(emptyList<String>(), names.value)
        assertTrue(config.reload(flags(strings = mapOf("names" to " a \n\nb\na\r\nc "))))
        assertEquals(listOf("a", "b", "c"), names.value)
        assertTrue(config.reload(flags()))
        assertEquals(emptyList<String>(), names.value)
    }

    @Test
    fun anOnlyTextChangeReturnsTrueAndRunsTheListenersButSameLinesDoNot() {
        val config = Config(listOf(listed))
        var calls = 0
        config.subscribe { calls++ }
        assertTrue(config.reload(flags(strings = mapOf("names" to "a\nb"))))
        assertEquals(1, calls)
        assertFalse(config.reload(flags(strings = mapOf("names" to "a\nb"))))
        assertFalse("blank lines and spaces change no entry", config.reload(flags(strings = mapOf("names" to " a\n\nb \n"))))
        assertEquals(1, calls)
        assertTrue(config.reload(flags(strings = mapOf("names" to "b\na"))))
        assertEquals(2, calls)
        assertFalse(config.isEnabled("listed"))
    }

    @Test
    fun aFlagSourceWithoutStringsLeavesALinesSettingEmpty() {
        val config = Config(listOf(listed))
        config.reload(flags(strings = mapOf("names" to "a")))
        config.reload(FlagSource { _, default -> default })
        assertEquals(emptyList<String>(), names.value)
    }

    private val visual = VisualSetting("visual", "t") { it }
    private val visualFeature = Feature("visual_feature", "t", "s", Category.MINE, defaultOn = false, setting = visual)

    @Test
    fun aVisualSettingKeepsItsRawStringAndReportsChangesOnlyWhenItDiffers() {
        val config = Config(listOf(visualFeature))
        var calls = 0
        config.subscribe { calls++ }
        assertEquals("", visual.value)
        assertTrue(config.reload(flags(strings = mapOf("visual" to " block:vip \n"))))
        assertEquals(" block:vip \n", visual.value)
        assertFalse(config.reload(flags(strings = mapOf("visual" to " block:vip \n"))))
        assertEquals(1, calls)
        assertTrue(config.reload(flags()))
        assertEquals("", visual.value)
        assertEquals(2, calls)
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
}
