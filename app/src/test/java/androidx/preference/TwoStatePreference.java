package androidx.preference;

import android.content.Context;

public abstract class TwoStatePreference extends Preference {
    private boolean checked;

    public TwoStatePreference(Context context) {
        super(context);
    }

    /** The real one reads the saved value as soon as the preference has a group, so the module only sets it from there. */
    public void setChecked(boolean checked) {
        if (getParent() == null) {
            throw new IllegalStateException("setChecked before the preference joined a group");
        }
        this.checked = checked;
    }

    public boolean isChecked() {
        return checked;
    }

    @Override
    public void performClick() {
        boolean next = !checked;
        if (callChangeListener(next)) {
            setChecked(next);
        }
    }
}
