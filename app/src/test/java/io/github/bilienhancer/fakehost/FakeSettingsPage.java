package io.github.bilienhancer.fakehost;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import androidx.preference.Preference;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;
import java.util.ArrayList;
import java.util.List;

/** A settings page with one category: feedback, about (opens [aboutFragment]), business. Orders as inflated. */
public abstract class FakeSettingsPage {
    public static final class RecordingContext extends ContextWrapper {
        public final List<Intent> started = new ArrayList<>();
        public RuntimeException failWith;

        public RecordingContext() {
            super(null);
        }

        @Override
        public void startActivity(Intent intent) {
            if (failWith != null) {
                throw failWith;
            }
            started.add(intent);
        }
    }

    public final RecordingContext context = new RecordingContext();
    public final PreferenceScreen screen = new PreferenceScreen(context);
    public PreferenceGroup category;
    public Preference about;

    protected void build(String aboutFragment) {
        category = new PreferenceGroup(context);
        screen.addPreference(category);
        category.addPreference(titled(context, "反馈", null));
        about = titled(context, "关于哔哩哔哩", aboutFragment);
        category.addPreference(about);
        category.addPreference(titled(context, "Advanced", null));
    }

    private static Preference titled(Context context, String title, String fragment) {
        Preference p = new Preference(context);
        p.setTitle(title);
        p.setFragment(fragment);
        return p;
    }
}
