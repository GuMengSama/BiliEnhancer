package io.github.bilipure.app

import android.content.Context
import io.github.bilipure.R
import io.github.bilipure.core.AdapterReport
import io.github.bilipure.core.AdapterStatus
import io.github.bilipure.core.HookStatus

/** Plain text for the diagnostics section. Values from the host are shown verbatim and never interpreted. */
object DiagnosticsText {
    fun adapter(context: Context, report: AdapterReport): String = when (val s = report.status) {
        AdapterStatus.Installed -> context.getString(R.string.adapter_installed, report.calls)
        is AdapterStatus.Missing -> context.getString(R.string.adapter_missing, s.what, report.calls)
        is AdapterStatus.Failed -> context.getString(R.string.adapter_failed, s.error, report.calls)
    }

    fun feature(context: Context, status: HookStatus): String = when (status) {
        HookStatus.Off -> context.getString(R.string.status_off)
        is HookStatus.Active -> context.getString(R.string.status_active, status.hits)
        is HookStatus.Missing -> context.getString(R.string.status_missing, status.what)
        is HookStatus.Failed -> context.getString(R.string.status_failed, status.error)
    }
}
