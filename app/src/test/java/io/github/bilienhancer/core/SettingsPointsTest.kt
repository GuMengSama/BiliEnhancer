package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsPointsTest {
    @Test
    fun theInAppExtrasNameTheCarrierPageTheTitleAndTheMarker() {
        assertEquals(
            mapOf<String, Any>(
                "extra:key:fragment" to "com.bilibili.app.preferences.fragment.WatermarkSettingsPrefFragment",
                "extra:key:title" to "BiliEnhancer",
                "io.github.bilienhancer.in_app" to true,
            ),
            SettingsPoints.inAppExtras("BiliEnhancer"),
        )
    }

    @Test
    fun theInAppExtrasIncludeCategoryNameWhenProvided() {
        assertEquals(
            mapOf<String, Any>(
                "extra:key:fragment" to "com.bilibili.app.preferences.fragment.WatermarkSettingsPrefFragment",
                "extra:key:title" to "视频播放",
                "io.github.bilienhancer.in_app" to true,
                "io.github.bilienhancer.category" to "PLAYER",
            ),
            SettingsPoints.inAppExtras("视频播放", Category.PLAYER),
        )
    }

    @Test
    fun theCarrierHooksItsOnCreatePreferences() {
        assertEquals(
            "com.bilibili.app.preferences.fragment.WatermarkSettingsPrefFragment.onCreatePreferences(android.os.Bundle,java.lang.String)",
            SettingsPoints.CARRIER_CREATE.id,
        )
        assertEquals("com.bilibili.app.preferences.BiliPreferencesActivity", SettingsPoints.HOST_ACTIVITY)
    }

    @Test
    fun theAvatarEntryHooksBaseMainFrameFragmentOnViewCreated() {
        assertEquals("tv.danmaku.bili.ui.main2.basic.BaseMainFrameFragment", SettingsPoints.MAIN_FRAME_FRAGMENT)
        assertEquals("avatar_layout", SettingsPoints.AVATAR_LAYOUT_ID)
        assertEquals(
            "tv.danmaku.bili.ui.main2.basic.BaseMainFrameFragment.onViewCreated(android.view.View,android.os.Bundle)",
            SettingsPoints.MAIN_FRAME_VIEW_CREATED.id,
        )
    }
}
