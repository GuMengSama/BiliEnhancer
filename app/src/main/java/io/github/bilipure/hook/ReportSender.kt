package io.github.bilipure.hook

import android.content.Context
import android.net.Uri
import android.os.Bundle
import io.github.bilipure.core.Contract
import io.github.bilipure.core.Diagnostics
import io.github.bilipure.core.DiagnosticsCodec
import io.github.bilipure.core.Logger

/** Pushes a report into the module app's provider. A failure is logged and goes no further. [context] is the host's application, null when there is none yet. */
class ReportSender(private val log: Logger, private val context: () -> Context?) {
    @Volatile private var host: String? = null

    fun send(diagnostics: Diagnostics) {
        val app = context()
        if (app == null) {
            log.warn("report: the host has no application yet")
            return
        }
        try {
            val extras = Bundle().apply { putStringArrayList(Contract.EXTRA_LINES, ArrayList(DiagnosticsCodec.encode(diagnostics))) }
            app.contentResolver.call(Uri.parse("content://${Contract.REPORT_AUTHORITY}"), Contract.METHOD_PUBLISH, null, extras)
        } catch (t: Throwable) {
            log.warn("report: could not reach ${Contract.MODULE_PACKAGE}", t)
        }
    }

    /** `9.21.0 (9210300)`, empty when the host's package info cannot be read. */
    fun hostVersion(): String {
        host?.let { return it }
        val app = context() ?: return ""
        return try {
            val info = app.packageManager.getPackageInfo(app.packageName, 0)
            "${info.versionName} (${info.longVersionCode})".also { host = it }
        } catch (_: Throwable) {
            ""
        }
    }

    companion object {
        /** `ActivityThread.currentApplication()`, a hidden API. */
        fun currentApplication(): Context? = try {
            Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as? Context
        } catch (_: Throwable) {
            null
        }
    }
}
