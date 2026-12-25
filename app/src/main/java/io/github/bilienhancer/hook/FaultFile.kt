package io.github.bilienhancer.hook

import android.os.Process
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.Feature
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.PointReport
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.ProcessFaults
import io.github.bilienhancer.core.Router
import java.io.File

/** What is broken in a [process] that installs only [points]. A point it leaves out on purpose is not missing. Null when all works. */
internal fun faultsIn(process: String, router: Router, features: List<Feature>, points: List<PointReport>): ProcessFaults? {
    val leftOut = features.flatMap { it.rules }.associate { it.point to PointStatus.Installed(Locator.NAME) }
    val broken = router.featureStatuses(leftOut + points.associate { it.id to it.status })
        .filter { it.status is HookStatus.Unhooked || it.status is HookStatus.Failed }
    if (broken.isEmpty()) return null
    val missing = broken.flatMap { (it.status as? HookStatus.Unhooked)?.points.orEmpty() }.toSet()
    return ProcessFaults(process, points.filter { it.id in missing }, broken)
}

/**
 * Hands the faults of a subprocess to the main process, which sends the report. As in [BlockFile], each process writes only
 * its own file in the host's data dir. A process without faults has none.
 */
class FaultFile(
    private val dir: File,
    process: String,
    private val log: Logger,
    private val pid: Int = Process.myPid(),
    private val runs: (pid: Int, process: String) -> Boolean = ::isRunning,
) {
    private val own = File(dir, "$PREFIX$process")
    private var saved: String? = null

    /** The first call replaces what an earlier run of this process left. Call it from one thread. */
    fun save(faults: ProcessFaults?) {
        val text = faults?.let { (listOf(pid.toString()) + DiagnosticsCodec.encode(it.asReport())).joinToString("\n") }.orEmpty()
        if (text == saved) return
        try {
            if (text.isEmpty()) {
                own.delete()
            } else {
                dir.mkdirs()
                val tmp = File(dir, "tmp-${own.name}")
                tmp.writeText(text)
                check(tmp.renameTo(own)) { "cannot replace $own" }
            }
            saved = text
        } catch (t: Throwable) {
            log.warn("faults: not saved", t)
        }
    }

    /** The faults of the other processes that still run or failed after [since], when this one started. Restarting Bilibili settles the rest. */
    fun others(since: Long): List<ProcessFaults> =
        dir.listFiles { file -> file.name.startsWith(PREFIX) && file.name != own.name }.orEmpty().sortedBy { it.name }.mapNotNull { file ->
            try {
                val lines = file.readLines()
                val report = DiagnosticsCodec.decode(lines.drop(1)) ?: return@mapNotNull null
                val current = file.lastModified() >= since || lines.first().toIntOrNull()?.let { runs(it, report.process) } == true
                if (current) ProcessFaults(report.process, report.points, report.features) else null
            } catch (t: Throwable) {
                log.warn("faults: cannot read $file", t)
                null
            }
        }

    private fun ProcessFaults.asReport() = Diagnostics(process, null, null, "", null, points, features)

    private companion object {
        const val PREFIX = "faults-"

        fun isRunning(pid: Int, process: String): Boolean =
            try {
                File("/proc/$pid/cmdline").readText().substringBefore('\u0000') == process
            } catch (_: Throwable) {
                false
            }
    }
}
