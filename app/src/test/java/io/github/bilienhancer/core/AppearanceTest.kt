package io.github.bilienhancer.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class AppearanceTest {
    @After
    fun reset() {
        Appearance.all.forEach { it.value = it.default }
    }

    @Test
    fun theHostStyleAndTheGlowCardAreTheDefaults() {
        assertEquals(SettingsStyle.HOST, Appearance.settingsStyle)
        assertEquals(StatusCardStyle.GLOW, StatusCardStyle.of(Appearance.STATUS_CARD.value))
    }

    @Test
    fun aStoredValueIsTheEntrysPositionSoNewEntriesGoAtTheEnd() {
        assertEquals(listOf(SettingsStyle.HOST, SettingsStyle.APP), SettingsStyle.entries.map { SettingsStyle.of(it.ordinal) })
        assertEquals(listOf("哔哩哔哩风格", "App 风格"), Appearance.SETTINGS_STYLE.values.map(Appearance.SETTINGS_STYLE.label))
        assertEquals(listOf("光晕", "磁贴"), Appearance.STATUS_CARD.values.map(Appearance.STATUS_CARD.label))
        assertEquals(listOf(0, 1), SettingsStyle.entries.map { it.ordinal })
        assertEquals(listOf(0, 1), StatusCardStyle.entries.map { it.ordinal })
    }

    @Test
    fun aValueNoEntryHasFallsBackToTheDefaultEntry() {
        assertEquals(SettingsStyle.HOST, SettingsStyle.of(-1))
        assertEquals(SettingsStyle.HOST, SettingsStyle.of(2))
        assertEquals(StatusCardStyle.GLOW, StatusCardStyle.of(-1))
        assertEquals(StatusCardStyle.GLOW, StatusCardStyle.of(2))
    }

    @Test
    fun theStyleTheHookReadsFollowsTheConfig() {
        val config = Config(emptyList())
        config.reload(flags(ints = mapOf("settings_style" to SettingsStyle.APP.ordinal)))
        assertEquals(SettingsStyle.APP, Appearance.settingsStyle)
    }
}
