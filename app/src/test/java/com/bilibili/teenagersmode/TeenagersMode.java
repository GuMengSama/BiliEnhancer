package com.bilibili.teenagersmode;

import android.app.Activity;

public final class TeenagersMode {
    public int shown;

    public void showDialogIfNeed(Activity activity) {
        shown++;
    }
}
