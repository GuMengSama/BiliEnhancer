package androidx.preference;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;

public class Preference implements Comparable<Preference> {
    private final Context context;
    private String fragment;
    private String key;
    private CharSequence title;
    private int order = Integer.MAX_VALUE;
    private boolean iconSpaceReserved = true;
    private Intent intent;
    PreferenceGroup parent;
    private Drawable icon;
    private int layout;
    private CharSequence summary;
    private boolean enabled = true;
    private boolean persistent = true;
    private OnPreferenceChangeListener changeListener;
    private PreferenceTap clickListener;

    /** Same shape as the host's: public, and its parameter is the listener type the setter takes. */
    public interface OnPreferenceChangeListener {
        boolean onPreferenceChange(Preference preference, Object newValue);
    }

    public Preference(Context context) {
        this.context = context;
    }

    public Context getContext() {
        return context;
    }

    public String getFragment() {
        return fragment;
    }

    public void setFragment(String fragment) {
        this.fragment = fragment;
    }

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public CharSequence getTitle() {
        return title;
    }

    public void setTitle(CharSequence title) {
        this.title = title;
    }

    public int getOrder() {
        return order;
    }

    public void setOrder(int order) {
        this.order = order;
    }

    public PreferenceGroup getParent() {
        return parent;
    }

    public void setIconSpaceReserved(boolean reserved) {
        this.iconSpaceReserved = reserved;
    }

    public boolean isIconSpaceReserved() {
        return iconSpaceReserved;
    }

    public Drawable getIcon() {
        return icon;
    }

    public void setIcon(Drawable icon) {
        this.icon = icon;
    }

    public void setLayoutResource(int layout) {
        this.layout = layout;
    }

    public final int getLayoutResource() {
        return layout;
    }

    public void setIntent(Intent intent) {
        this.intent = intent;
    }

    public Intent getIntent() {
        return intent;
    }

    public CharSequence getSummary() {
        return summary;
    }

    public void setSummary(CharSequence summary) {
        this.summary = summary;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isPersistent() {
        return persistent;
    }

    public void setPersistent(boolean persistent) {
        this.persistent = persistent;
    }

    public void setOnPreferenceChangeListener(OnPreferenceChangeListener listener) {
        this.changeListener = listener;
    }

    public void setOnPreferenceClickListener(PreferenceTap listener) {
        this.clickListener = listener;
    }

    protected boolean callChangeListener(Object newValue) {
        return changeListener == null || changeListener.onPreferenceChange(this, newValue);
    }

    /** What a tap on the row does. */
    public void performClick() {
        if (clickListener != null) {
            clickListener.a(this);
        }
    }

    @Override
    public int compareTo(Preference other) {
        if (order != other.order) {
            return order - other.order;
        }
        if (title == other.title) {
            return 0;
        }
        if (title == null) {
            return 1;
        }
        if (other.title == null) {
            return -1;
        }
        return title.toString().compareToIgnoreCase(other.title.toString());
    }
}
