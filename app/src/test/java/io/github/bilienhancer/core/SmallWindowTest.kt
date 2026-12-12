package io.github.bilienhancer.core

import org.junit.Test

class SmallWindowTest : PlayeruniteTest() {
    @Test
    fun onlyUnlocksSmallWindow() {
        assertOnlyUnlocks(smallWindow, Playerunite.SettingType.SMALL_WINDOW, Playerunite.ConfType.SMALLWINDOW)
    }
}
