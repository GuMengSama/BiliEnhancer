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
    fun theCarrierHooksItsOnCreatePreferences() {
        assertEquals(
            "com.bilibili.app.preferences.fragment.WatermarkSettingsPrefFragment.onCreatePreferences(android.os.Bundle,java.lang.String)",
            SettingsPoints.CARRIER_CREATE.id,
        )
        assertEquals("com.bilibili.app.preferences.BiliPreferencesActivity", SettingsPoints.HOST_ACTIVITY)
    }
}
