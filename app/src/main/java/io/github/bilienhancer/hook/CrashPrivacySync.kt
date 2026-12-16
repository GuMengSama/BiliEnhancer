package io.github.bilienhancer.hook

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.bilienhancer.core.BUGLY_NO_USER
import io.github.bilienhancer.core.BUVID_USER_DATA
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Logger

/** A live enable must also clear an ID set earlier in this process. Cold starts use the setter hook. */
internal fun watchCrashPrivacy(config: Config, loader: ClassLoader, log: Logger) {
    var enabled = config.isEnabled(Features.CRASH_PRIVACY)
    config.subscribe {
        val next = config.isEnabled(Features.CRASH_PRIVACY)
        val clear = next && !enabled
        enabled = next
        if (clear) Handler(Looper.getMainLooper()).post {
            if (!config.isEnabled(Features.CRASH_PRIVACY)) return@post
            val sdk = try {
                loader.loadClass("com.tencent.bugly.crashreport.CrashReport")
            } catch (failure: Throwable) {
                log.warn("Could not load Bugly", failure)
                return@post
            }
            try {
                if (sdk.getMethod("getUserId").invoke(null) != BUGLY_NO_USER) {
                    sdk.getMethod("setUserId", String::class.java).invoke(null, BUGLY_NO_USER)
                }
            } catch (failure: Throwable) {
                log.warn("Could not reset Bugly user ID", failure)
            }
            // Stored reports and native crash records are handled separately during packet construction.
            val context = ReportSender.currentApplication() ?: return@post
            try {
                sdk.getMethod("removeUserData", Context::class.java, String::class.java).invoke(null, context, BUVID_USER_DATA)
            } catch (failure: Throwable) {
                log.warn("Could not clear Bugly BUVID", failure)
            }
        }
    }
}
