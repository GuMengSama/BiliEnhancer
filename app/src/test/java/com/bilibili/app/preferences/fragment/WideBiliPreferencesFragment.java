package com.bilibili.app.preferences.fragment;

import android.app.Activity;
import android.os.Bundle;
import androidx.preference.Preference;
import androidx.preference.PreferenceScreen;
import io.github.bilienhancer.fakehost.FakeSettingsPage;

public final class WideBiliPreferencesFragment extends FakeSettingsPage {
    public final void onCreatePreferences(Bundle bundle, String rootKey) {
        build("com.bilibili.app.preferences.fragment.WideHelpFragment");
    }

    public final boolean onPreferenceTreeClick(Preference preference) {
        return false;
    }

    public PreferenceScreen getPreferenceScreen() {
        return screen;
    }

    public Activity getActivity() {
        return null;
    }
}
