package tv.danmaku.bili.ui.main2.basic;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;

public class BaseMainFrameFragment {
    public Activity activity;

    public void onViewCreated(View view, Bundle bundle) {}

    public Activity getActivity() {
        return activity;
    }
}
