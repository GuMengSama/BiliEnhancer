package io.github.bilienhancer.hook

import android.util.Log
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.Redact
import io.github.bilienhancer.core.Thrown
import io.github.libxposed.api.XposedInterface

/**
 * Everything goes to logcat under [TAG]. Warnings and errors also go to the framework log. A release build writes what a report
 * could hold as well: no message an error quotes from elsewhere, and never the error itself, which would print it.
 */
class AndroidLogger(private val xposed: XposedInterface, private val raw: Boolean = BuildConfig.DEBUG) : Logger {
    /** Takes what identifies the person out of a line. The runtime replaces it by one that knows what they typed. */
    @Volatile var redact: (String) -> String = { Redact.text(it) }

    override fun info(message: String) {
        Log.i(TAG, if (raw || !Redact.mayIdentify(message)) message else clean(message))
    }

    override fun warn(message: String, error: Throwable?) = write(Log.WARN, message, error)

    override fun error(message: String, error: Throwable?) = write(Log.ERROR, message, error)

    private fun write(priority: Int, message: String, error: Throwable?) {
        val text = if (raw) message else safe(message, error)
        val cause = error.takeIf { raw }
        if (priority == Log.WARN) Log.w(TAG, text, cause) else Log.e(TAG, text, cause)
        try {
            if (cause == null) xposed.log(priority, TAG, text) else xposed.log(priority, TAG, text, cause)
        } catch (_: Throwable) {
            // The framework log is best effort.
        }
    }

    private fun safe(message: String, error: Throwable?): String {
        val line = clean(message)
        if (error == null) return line
        val what = Thrown.describe(error, redact)
        return (listOf(if (what in line) line else "$line: $what") + Thrown.trace(error, redact)).joinToString("\n\t")
    }

    private fun clean(text: String): String = try {
        redact(text)
    } catch (_: Throwable) {
        "(a line that could not be made safe)"
    }

    companion object {
        const val TAG = Contract.LOG_TAG
    }
}
