package io.github.bilienhancer.hook

import android.os.Handler
import android.os.Looper
import io.github.bilienhancer.core.BUGLY_NO_USER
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
            try {
                val sdk = loader.loadClass("com.tencent.bugly.crashreport.CrashReport")
                if (sdk.getMethod("getUserId").invoke(null) != BUGLY_NO_USER) {
                    sdk.getMethod("setUserId", String::class.java).invoke(null, BUGLY_NO_USER)
                }
            } catch (failure: Throwable) {
                log.warn("Could not reset Bugly user ID", failure)
            }
        }
    }
}
