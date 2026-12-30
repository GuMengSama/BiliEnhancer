package io.github.bilienhancer.hook

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import androidx.core.net.toUri
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.Receipt

class ReportSender(private val log: Logger, private val context: () -> Context?) {
    @Volatile private var host: String? = null

    /** Hands over a report that is [DiagnosticsCodec.encode]d, by [method], and says what became of report [id]. */
    fun send(id: String?, lines: List<String>, method: String = Contract.METHOD_PUBLISH): Receipt {
        val app = context()
        if (app == null) {
            log.warn("report: the host has no application yet")
            return Receipt.UNCONFIRMED
        }
        return try {
            val extras = Bundle().apply {
                putStringArrayList(Contract.EXTRA_LINES, ArrayList(lines))
                putString(Contract.EXTRA_REPORT_ID, id)
            }
            val reply = app.contentResolver.call("content://${Contract.REPORT_AUTHORITY}".toUri(), method, null, extras)
            Receipt.of(id, reply?.getString(Contract.EXTRA_REPORT_ID), reply?.getString(Contract.EXTRA_OUTCOME))
                .also { if (it != Receipt.STORED) log.warn("report: not confirmed as stored: $it") }
        } catch (t: Throwable) {
            log.warn("report: could not reach ${Contract.MODULE_PACKAGE}", t)
            Receipt.UNCONFIRMED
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
