package tv.danmaku.bili.update.api;

import android.app.Activity;
import android.content.Context;
import bolts.Task;
import tv.danmaku.bili.update.api.updater.IUpdater;

public final class UpdateHelper {
    public static int startupChecks;
    public static int cacheLookups;
    public static int manualChecks;

    public static void reset() {
        startupChecks = 0;
        cacheLookups = 0;
        manualChecks = 0;
    }

    public static void checkUpdateInStartup(Activity activity, IUpdater updater) {
        startupChecks++;
    }

    public static Task<String> getExistingForceUpdate(Activity activity) {
        cacheLookups++;
        return Task.forResult("cached-force-update");
    }

    public static void checkUpdateAndShowDialog(Context context, IUpdater updater) {
        manualChecks++;
    }
}
