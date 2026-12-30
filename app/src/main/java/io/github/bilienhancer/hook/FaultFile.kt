package io.github.bilienhancer.hook

import android.os.Process
import android.os.SystemClock
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.EventRecord
import io.github.bilienhancer.core.Feature
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Ids
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.Origin
import io.github.bilienhancer.core.PointReport
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.ProcessFaults
import io.github.bilienhancer.core.Router
import io.github.bilienhancer.core.Thrown
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * What is broken in a [process] that installs only [points], where [starts] kept parts from starting, and what its rules did.
 * A point it leaves out on purpose is not missing, and the rules on it are not listed.
 */
internal fun faultsIn(
    process: String, router: Router, features: List<Feature>, points: List<PointReport>, starts: List<Thrown> = emptyList(),
): ProcessFaults {
    val here = points.associate { it.id to it.status }
    val leftOut = features.flatMap { it.rules }.associate { it.point to PointStatus.Installed(Locator.NAME) }
    val broken = router.featureStatuses(leftOut + here).filter { it.status is HookStatus.Unhooked || it.status is HookStatus.Failed }
    val missing = broken.flatMap { (it.status as? HookStatus.Unhooked)?.points.orEmpty() }.toSet()
    val byKey = features.associateBy { it.key }
    val rules = router.ruleReports(here).filter { byKey.getValue(it.feature).rules[it.number].point in here }
    return ProcessFaults(process, points.filter { it.id in missing }, broken, starts + router.thrown, rules)
}

/**
 * Keeps a report of the current run of each process of the host, so that the next run still has what this one can no longer
 * send. As in [BlockFile], each process writes only its own file in the host's data dir. The main process reads the others',
 * and sends for all. The pid in a file's first line is for this device only and never sent.
 */
class FaultFile(
    private val dir: File,
    private val process: String,
    private val log: Logger,
    private val pid: Int = Process.myPid(),
    private val runs: (pid: Int, process: String) -> Boolean = ::isRunning,
) {
    /** A run that is over. The process started its [next] one at that time, in epoch milliseconds, null when it has not. */
    class Past(val file: File, val pid: Int?, val next: Long?, val report: Diagnostics)

    private val own = File(dir, "$PREFIX$process")
    private var failed = false

    /**
     * Sets the report of the run before this one aside, which started at [started]. Call it before the first [save]. The host is
     * starting meanwhile, so the report is not read: a file this process wrote since then is its own.
     */
    fun rotate(started: Long) {
        try {
            if (!own.isFile) return
            if (own.lastModified() >= started && own.bufferedReader().use { it.readLine() }?.toIntOrNull() == pid) return
            check(own.renameTo(File(dir, "$PAST$process$SEPARATOR$started"))) { "cannot move the report of the last run" }
        } catch (t: Throwable) {
            log.warn("faults: the last run is not kept", t)
        }
    }

    /** Replaces the report of this run. Call it from one thread. */
    fun save(report: Diagnostics) {
        try {
            dir.mkdirs()
            val tmp = File(dir, "tmp-${own.name}")
            tmp.writeText((listOf(pid.toString()) + DiagnosticsCodec.encode(report)).joinToString("\n"))
            check(tmp.renameTo(own)) { "cannot replace the report of this run" }
            failed = false
        } catch (t: Throwable) {
            if (!failed) log.warn("faults: not saved", t)
            failed = true
        }
    }

    /** The other processes that still run or ran after [since], when this one started. */
    fun others(since: Long): List<ProcessFaults> = otherFiles().filter { isCurrent(it, since) }.map { (_, _, _, report) ->
        ProcessFaults(
            report.process, report.points, report.features, report.thrown, report.rules, report.events, report.origin?.run, report.branches, report.moments,
            report.started, report.module, report.config, report.revision,
        )
    }

    /** Whether another process runs right now. */
    fun hasCompany(): Boolean = otherFiles().any { file -> file.pid?.let { runs(it, file.report.process) } == true }

    /** The runs that ended before this process started at [since], the oldest first. */
    fun past(since: Long): List<Past> =
        (files(PAST).map { Past(it.file, it.pid, it.file.name.substringAfterLast(SEPARATOR).toLongOrNull(), it.report) } +
            otherFiles().filterNot { isCurrent(it, since) }.map { Past(it.file, it.pid, null, it.report) }).sortedBy { it.report.started ?: 0 }

    /** Forgets [past], which has arrived. The process it is of replaces its own file itself. */
    fun settle(past: Past) {
        if (past.file.name.startsWith(PAST)) past.file.delete()
    }

    /** Of each process the last run stays, and the last one in which something went wrong. */
    fun prune(now: Long = System.currentTimeMillis()) {
        for (file in dir.listFiles().orEmpty()) if (file.name.startsWith(PAST) && file.lastModified() < now - KEEP_MS) file.delete()
        for ((_, of) in files(PAST).groupBy { it.report.process }) {
            val newest = of.sortedByDescending { it.report.started ?: 0 }
            val kept = setOfNotNull(newest.first(), newest.firstOrNull { it.report.hasFault })
            for (file in newest) if (file !in kept) file.file.delete()
        }
    }

    private data class Saved(val file: File, val pid: Int?, val modified: Long, val report: Diagnostics)

    private fun isCurrent(saved: Saved, since: Long) = saved.modified >= since || saved.pid?.let { runs(it, saved.report.process) } == true

    private fun otherFiles() = files(PREFIX).filter { it.file.name != own.name }

    private fun files(prefix: String): List<Saved> =
        dir.listFiles { file -> file.name.startsWith(prefix) }.orEmpty().sortedBy { it.name }.mapNotNull { file ->
            try {
                read(file)
            } catch (t: Throwable) {
                log.warn("faults: cannot read ${file.name}", t)
                null
            }
        }

    /** Null for a file that holds no report. */
    private fun read(file: File): Saved? {
        val lines = file.readLines()
        return DiagnosticsCodec.decode(lines.drop(1))?.let { Saved(file, lines.first().toIntOrNull(), file.lastModified(), it) }
    }

    private companion object {
        const val PREFIX = "faults-"
        const val PAST = "past-"
        const val SEPARATOR = "~"
        const val KEEP_MS = 48 * 3_600_000L

        fun isRunning(pid: Int, process: String): Boolean =
            try {
                File("/proc/$pid/cmdline").readText().substringBefore('\u0000') == process
            } catch (_: Throwable) {
                false
            }
    }
}

/** What there is to say of a run that is still starting. Small, as it is written while the host starts. */
internal fun startRecord(process: String, config: String, started: Long, origin: Origin, step: String?, thrown: List<Thrown> = emptyList()) = Diagnostics(
    process, host = null, apk = null, config = config, answers = null, points = emptyList(), features = emptyList(), started = started, module = RUNNING_MODULE, thrown = thrown, origin = origin, step = step,
)

/**
 * Has what [build] says of this run saved in the background: at once after something urgent, else once a second while there is
 * something new, and not before the host's start is over, which is in [startup] milliseconds. Costs the caller no more than a
 * flag. [later] runs a task on the one thread that writes. What only [counted] up is saved less often.
 */
internal class RunRecord(
    private val file: FaultFile?,
    private val log: Logger,
    private val later: (delayMs: Long, task: () -> Unit) -> Unit,
    private val startup: () -> Long = { HookScanner.STARTUP_DELAY_MS - sinceStart() },
    private val build: () -> Diagnostics,
) {
    private val due = AtomicBoolean()
    private val urgentDue = AtomicBoolean()
    private val countDue = AtomicBoolean()

    fun changed(urgent: Boolean = false) {
        if (file == null) return
        if (urgent) saveIn(urgentDue) { 0 } else saveIn(due) { maxOf(BATCH_MS, startup()) }
    }

    /** There are new counts, which may be often while the person scrolls. A run that is killed has them but for the last moments. */
    fun counted() {
        if (file != null) saveIn(countDue) { maxOf(COUNT_MS, startup()) }
    }

    private inline fun saveIn(flag: AtomicBoolean, delay: () -> Long) {
        if (!flag.compareAndSet(false, true)) return
        later(delay()) {
            flag.set(false)
            save()
        }
    }

    /** Whether this run's file says more than that it started. */
    private var full = false

    /** Keeps [what] a run that is still starting has to say, unless more is there already. Only on the thread that writes. */
    fun saveStart(what: Diagnostics) {
        if (!full) file?.save(what)
    }

    /** Only on the thread that writes. */
    fun save() {
        try {
            file?.save(build())
            full = true
        } catch (t: Throwable) {
            log.warn("faults: could not say what is wrong", t)
        }
    }

    private companion object {
        const val BATCH_MS = 1000L
        const val COUNT_MS = 5000L
    }
}

/** Numbers the snapshots of one [run]. */
internal class Snapshots(private val run: String) {
    private val made = AtomicLong()

    fun next() = Origin(run, Ids.next(), made.incrementAndGet(), System.currentTimeMillis())
}

/** Milliseconds since this process started, by a clock that only goes forward. */
internal fun sinceStart(): Long = SystemClock.uptimeMillis() - Process.getStartUptimeMillis()

/** The same with the time the device slept, so that added to when the process started it gives the time of day. */
internal fun age(): Long = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
