package io.github.bilienhancer.app

import android.content.Context
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.R
import io.github.bilienhancer.core.AdapterKind
import io.github.bilienhancer.core.Cause
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.Fault
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointNames
import io.github.bilienhancer.core.PointReport
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.isInstalled
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DiagnosticsText {
    fun pointName(context: Context, id: String): String = when (id) {
        AdapterKind.MOSS.id -> context.getString(R.string.adapter_moss)
        AdapterKind.REST.id -> context.getString(R.string.adapter_rest)
        AdapterKind.KX.id -> context.getString(R.string.adapter_kotlinx)
        else -> PointNames.short(id)
    }

    fun point(context: Context, report: PointReport): String = when (val s = report.status) {
        is PointStatus.Installed ->
            context.getString(if (s.by == Locator.NAME) R.string.point_installed else R.string.point_installed_fingerprint, report.calls)
        is PointStatus.NotFound -> context.getString(R.string.point_not_found, s.reason)
        is PointStatus.InstallFailed ->
            context.getString(if (s.by == Locator.NAME) R.string.point_install_failed else R.string.point_install_failed_fingerprint, s.reason)
        PointStatus.Pending -> context.getString(R.string.point_pending)
    }

    fun points(context: Context, points: List<PointReport>): String {
        val missing = points.count { !it.status.isInstalled }
        val byFingerprint = points.count { (it.status as? PointStatus.Installed)?.by == Locator.FINGERPRINT }
        val counts = if (missing == 0) context.getString(R.string.hooks_all_installed, points.size)
        else context.getString(R.string.hooks_some_missing, missing, points.size)
        return if (byFingerprint == 0) counts else counts + context.getString(R.string.hooks_by_fingerprint, byFingerprint)
    }

    /** `:web` for `tv.danmaku.bili:web`. */
    fun processName(process: String): String = process.removePrefix(Contract.HOST_PACKAGE)

    fun faults(context: Context, faults: List<Fault>): String = faults.joinToString("\n\n") { fault ->
        listOfNotNull(fault.process?.let(::processName), cause(context, fault.cause)).joinToString("\n")
    }

    private fun cause(context: Context, cause: Cause): String = when (cause) {
        is Cause.Unhooked -> cause.points.joinToString("\n\n") { "${pointName(context, it.id)}\n${point(context, it)}" }
        is Cause.Error -> context.getString(R.string.status_failed, cause.message)
    }

    /** The text 复制报告 puts on the clipboard: versions, then the report as Bilibili sent it. */
    fun report(context: Context, link: Link, report: StoredReport): String = buildList {
        add("BiliEnhancer ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        add(
            when (link) {
                is Link.Connected -> context.getString(R.string.framework_version, link.info.name, link.info.version, link.info.api)
                Link.Disconnected -> context.getString(R.string.framework_disconnected)
            },
        )
        add(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(report.receivedAt)))
        addAll(DiagnosticsCodec.encode(report.diagnostics))
    }.joinToString("\n")

    /** The time alone only says when for a report from today. */
    fun updated(context: Context, receivedAt: Long, now: Long = System.currentTimeMillis()): String {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val pattern = if (day.format(Date(receivedAt)) == day.format(Date(now))) "HH:mm:ss" else "yyyy-MM-dd HH:mm"
        return context.getString(R.string.hooks_updated, SimpleDateFormat(pattern, Locale.getDefault()).format(Date(receivedAt)))
    }

    fun rescan(context: Context, state: Rescan, report: StoredReport?): String? = when (state) {
        Rescan.Idle -> null
        is Rescan.Waiting -> context.getString(R.string.rescan_waiting)
        is Rescan.NoAnswer -> context.getString(
            if (report?.predates(moduleUpdatedAt(context)) == true) R.string.rescan_no_answer_updated else R.string.rescan_no_answer,
        )
    }

    private fun moduleUpdatedAt(context: Context): Long = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
}
