package com.bilibili.app.preferences;

import android.app.Activity;
import android.os.Bundle;
import androidx.preference.Preference;
import androidx.preference.PreferenceScreen;
import io.github.bilienhancer.fakehost.FakeSettingsPage;

public class BiliPreferencesActivity {
    /** Same members as the host fragment that the entry hooks, over a fake preference tree. */
    public static class BiliPreferencesFragment extends FakeSettingsPage {
        public void onCreatePreferences(Bundle bundle, String rootKey) {
            build("com.bilibili.app.preferences.fragment.HelpFragment");
        }

        public boolean onPreferenceTreeClick(Preference preference) {
            return false;
        }

        public PreferenceScreen getPreferenceScreen() {
            return screen;
        }

        public Activity getActivity() {
            return null;
        }
    }
}
