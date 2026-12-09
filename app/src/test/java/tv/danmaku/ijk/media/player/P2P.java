package tv.danmaku.ijk.media.player;

import android.content.Context;

public final class P2P {
    public interface OnlineConfigProvider {
        String getConfig();
    }

    public static int getInstanceCalls;
    public static P2P instance;
    public static String lastTrackerUrl;

    private P2P() {}

    public static P2P getInstance(Context context, String trackerUrl, OnlineConfigProvider provider) {
        getInstanceCalls++;
        lastTrackerUrl = trackerUrl;
        if (instance == null) {
            instance = new P2P();
        }
        return instance;
    }

    public static void reset() {
        getInstanceCalls = 0;
        instance = null;
        lastTrackerUrl = null;
    }
}
