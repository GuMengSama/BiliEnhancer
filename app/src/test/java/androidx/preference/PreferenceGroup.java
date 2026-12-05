package androidx.preference;

import android.content.Context;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class PreferenceGroup extends Preference {
    private final List<Preference> children = new ArrayList<>();

    public PreferenceGroup(Context context) {
        super(context);
    }

    /** Same insertion rule as the real group: binary search by order, then title. */
    public boolean addPreference(Preference preference) {
        if (children.contains(preference)) {
            return true;
        }
        if (preference.getOrder() == Integer.MAX_VALUE) {
            preference.setOrder(children.size());
        }
        int at = Collections.binarySearch(children, preference);
        if (at < 0) {
            at = -at - 1;
        }
        preference.parent = this;
        children.add(at, preference);
        return true;
    }

    public void removeAll() {
        for (Preference child : children) {
            child.parent = null;
        }
        children.clear();
    }

    public int getPreferenceCount() {
        return children.size();
    }

    public Preference getPreference(int index) {
        return children.get(index);
    }
}
