package com.bilibili.teenagersmode;

import android.app.Activity;

public final class TeenagersMode {
    /** How many times the reminder really came up. */
    public int shown;

    public void showDialogIfNeed(Activity activity) {
        shown++;
    }
}
