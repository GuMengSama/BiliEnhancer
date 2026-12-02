package androidx.preference;

import android.content.Context;
import android.content.Intent;

public class Preference implements Comparable<Preference> {
    private final Context context;
    private String fragment;
    private String key;
    private CharSequence title;
    private int order = Integer.MAX_VALUE;
    private boolean iconSpaceReserved = true;
    private Intent intent;
    PreferenceGroup parent;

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

    public void setIntent(Intent intent) {
        this.intent = intent;
    }

    public Intent getIntent() {
        return intent;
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
