package com.bilibili.app.dialogmanager;

import android.content.Context;
import java.util.ArrayList;
import java.util.List;

public class MainDialogManager {
    public static final List<String> added = new ArrayList<>();

    public static boolean addDialog(DialogManagerInfo info, Context context) {
        added.add(info.getKey());
        return true;
    }

    public static class DialogManagerInfo {
        private final String key;

        public DialogManagerInfo(String key) {
            this.key = key;
        }

        public String getKey() {
            return key;
        }
    }
}
