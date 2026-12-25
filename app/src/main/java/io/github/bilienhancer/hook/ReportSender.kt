package io.github.bilienhancer.hook

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import androidx.core.net.toUri
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.Logger

class ReportSender(private val log: Logger, private val context: () -> Context?) {
    @Volatile private var host: String? = null

    /** Whether the module app got it. */
    fun send(diagnostics: Diagnostics): Boolean {
        val app = context()
        if (app == null) {
            log.warn("report: the host has no application yet")
            return false
        }
        return try {
            val extras = Bundle().apply { putStringArrayList(Contract.EXTRA_LINES, ArrayList(DiagnosticsCodec.encode(diagnostics))) }
            app.contentResolver.call("content://${Contract.REPORT_AUTHORITY}".toUri(), Contract.METHOD_PUBLISH, null, extras)
            true
        } catch (t: Throwable) {
            log.warn("report: could not reach ${Contract.MODULE_PACKAGE}", t)
            false
        }
    }

    fun hostVersion(): String? {
        host?.let { return it }
        val app = context() ?: return null
        return try {
            val info = app.packageManager.getPackageInfo(app.packageName, 0)
            "${info.versionName} (${info.longVersionCode})".also { host = it }
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        @SuppressLint("PrivateApi")
        fun currentApplication(): Context? = try {
            Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as? Context
        } catch (_: Throwable) {
            null
        }
    }
}
