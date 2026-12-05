package com.bilibili.app.preferences.fragment;

import android.app.Activity;
import android.os.Bundle;
import androidx.preference.PreferenceScreen;
import io.github.bilienhancer.fakehost.FakeSettingsPage;

/** The host's small settings page that BiliEnhancer's page takes over. Its own rows stand in for the watermark picker. */
public final class WatermarkSettingsPrefFragment extends FakeSettingsPage {
    public Activity activity;

    public void onCreatePreferences(Bundle bundle, String rootKey) {
        build("watermark");
    }

    public PreferenceScreen getPreferenceScreen() {
        return screen;
    }

    public Activity getActivity() {
        return activity;
    }
}
