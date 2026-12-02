package tv.danmaku.bili.splash.ad.core;

import tv.danmaku.bili.splash.ad.model.SplashSource;

public final class SplashOrderSelectComponentKt {
    /** Stands in for the disk read and order selection the real method does. */
    public static int loads;

    public static void loadSplashForShowInner(boolean preload, SplashSource source) {
        loads++;
    }
}
