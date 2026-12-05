package io.github.bilienhancer.hook

import android.util.Log
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Logger
import io.github.libxposed.api.XposedInterface

/** Everything goes to logcat under [TAG]. Warnings and errors also go to the framework log. */
class AndroidLogger(private val xposed: XposedInterface) : Logger {
    override fun info(message: String) {
        Log.i(TAG, message)
    }

    override fun warn(message: String, error: Throwable?) {
        Log.w(TAG, message, error)
        toFramework(Log.WARN, message, error)
    }

    override fun error(message: String, error: Throwable?) {
        Log.e(TAG, message, error)
        toFramework(Log.ERROR, message, error)
    }

    private fun toFramework(priority: Int, message: String, error: Throwable?) {
        try {
            if (error == null) xposed.log(priority, TAG, message) else xposed.log(priority, TAG, message, error)
        } catch (_: Throwable) {
            // The framework log is best effort.
        }
    }

    companion object {
        const val TAG = Contract.LOG_TAG
    }
}
