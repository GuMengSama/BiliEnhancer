package io.github.bilipure.app

import android.content.Context
import io.github.bilipure.R
import io.github.bilipure.core.AdapterKind
import io.github.bilipure.core.Diagnostics
import io.github.bilipure.core.Features
import io.github.bilipure.core.HookStatus
import io.github.bilipure.core.PointNames
import io.github.bilipure.core.PointReport
import io.github.bilipure.core.PointStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Plain text for what the host reported. Values from the host are shown verbatim and never interpreted. */
object DiagnosticsText {
    /** The adapters' points have names of their own, a method point's name is its short id. */
    fun pointName(context: Context, id: String): String = when (id) {
        AdapterKind.MOSS.id -> context.getString(R.string.adapter_moss)
        AdapterKind.REST.id -> context.getString(R.string.adapter_rest)
        AdapterKind.KX.id -> context.getString(R.string.adapter_kotlinx)
        else -> PointNames.short(id)
    }

    fun point(context: Context, report: PointReport): String = when (val s = report.status) {
        PointStatus.Installed -> context.getString(R.string.point_installed, report.calls)
        is PointStatus.NotFound -> context.getString(R.string.point_not_found, s.reason)
        is PointStatus.InstallFailed -> context.getString(R.string.point_install_failed, s.reason)
        PointStatus.Pending -> context.getString(R.string.point_pending)
    }

    /** The point's status, then the features that use it. */
    fun pointRow(context: Context, report: PointReport): String {
        val users = Features.using(report.id)
        val status = point(context, report)
        return if (users.isEmpty()) status else "$status\n" + context.getString(R.string.point_used_by, users.joinToString("、") { it.title })
    }

    fun feature(context: Context, status: HookStatus): String = when (status) {
        HookStatus.Off -> context.getString(R.string.status_off)
        is HookStatus.Active -> context.getString(R.string.status_active, status.hits)
        is HookStatus.Unhooked -> context.getString(R.string.status_unhooked, status.points.joinToString("、") { PointNames.short(it) })
        is HookStatus.Failed -> context.getString(R.string.status_failed, status.error)
    }

    /** `哔哩哔哩 9.21.0 (9210300)：15 个 hook 点全部装上`, or how many of them are not installed. */
    fun summary(context: Context, report: Diagnostics): String {
        val who = if (report.host.isEmpty()) context.getString(R.string.bilibili) else context.getString(R.string.bilibili_version, report.host)
        val missing = report.points.count { it.status != PointStatus.Installed }
        return if (missing == 0) {
            context.getString(R.string.hooks_all_installed, who, report.points.size)
        } else {
            context.getString(R.string.hooks_some_missing, who, missing, report.points.size)
        }
    }

    fun updated(context: Context, receivedAt: Long): String =
        context.getString(R.string.hooks_updated, SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(receivedAt)))

    fun rescan(context: Context, state: Rescan): String? = when (state) {
        Rescan.Idle -> null
        is Rescan.Waiting -> context.getString(R.string.rescan_waiting)
        is Rescan.NoAnswer -> context.getString(R.string.rescan_no_answer)
    }
}
