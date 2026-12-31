package io.github.bilienhancer.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.Receipt
import io.github.bilienhancer.core.RunExit
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

data class StoredReport(val diagnostics: Diagnostics, val receivedAt: Long) {
    /** True when the host that sent this started before [time]: a module updated since cannot reach it until it restarts. */
    fun predates(time: Long): Boolean = diagnostics.started?.let { it < time } == true

    /** True when the module in the host that sent this can restart it. So can any later one, as a module only goes forward. */
    val canRestart: Boolean
        get() = diagnostics.module?.substringAfter('(')?.substringBefore(')')?.toIntOrNull()?.let { it >= RESTART_SINCE } == true

    fun encode(): String = (listOf(receivedAt.toString()) + DiagnosticsCodec.encode(diagnostics)).joinToString("\n")

    companion object {
        /** The versionCode of the first release that restarts Bilibili. */
        private const val RESTART_SINCE = 7

        fun decode(text: String): StoredReport? {
            val lines = text.split('\n')
            val receivedAt = lines.first().toLongOrNull() ?: return null
            return DiagnosticsCodec.decode(lines.drop(1))?.let { StoredReport(it, receivedAt) }
        }
    }
}

/**
 * The newest report of the run that goes on, in a file of its own, and next to it the runs that are over: of each process the last
 * one and the last one in which something went wrong, for two days.
 */
object ReportStore {
    private const val FILE = "report.txt"
    private const val DIR = "runs"
    private const val KEEP_MS = 48 * 3_600_000L

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private var loaded = false
    private var current: StoredReport? = null

    /** Whether [current] is on disk. */
    private var kept = false
    private var past: List<StoredReport> = emptyList()

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    @Synchronized
    fun read(context: Context): StoredReport? {
        load(context)
        return current
    }

    /** Read both generations under one lock, even if the host restarts while the document picker is open. */
    @Synchronized
    fun snapshot(context: Context, now: Long = System.currentTimeMillis()): Pair<StoredReport?, List<StoredReport>> {
        load(context)
        if (past.any { it.receivedAt <= now - KEEP_MS }) prune(context, now)
        return current to past
    }

    /** Takes a report of the run that goes on. An older one never replaces a newer one, and the same one again changes nothing. */
    @Synchronized
    fun put(context: Context, diagnostics: Diagnostics, receivedAt: Long = System.currentTimeMillis()): Receipt {
        load(context)
        val before = current
        val origin = diagnostics.origin
        val known = before?.diagnostics?.origin
        if (before != null && origin != null && known != null) {
            when {
                origin.report == known.report -> if (kept) return Receipt.STORED
                origin.run == known.run -> if (origin.seq < known.seq) return Receipt.REJECTED
                (diagnostics.started ?: 0) < (before.diagnostics.started ?: 0) -> return putPast(context, diagnostics, receivedAt)
            }
        }
        if (before != null && before.diagnostics.origin?.run != origin?.run) archive(context, before)
        val report = StoredReport(diagnostics, receivedAt)
        current = report
        kept = write(File(context.filesDir, FILE), report)
        tell()
        return if (kept) Receipt.STORED else Receipt.MEMORY_ONLY
    }

    /** Takes the report of a run that is over, which never becomes the current one. */
    @Synchronized
    fun putPast(context: Context, diagnostics: Diagnostics, receivedAt: Long = System.currentTimeMillis()): Receipt {
        load(context)
        val stored = archive(context, StoredReport(diagnostics, receivedAt))
        tell()
        return if (stored) Receipt.STORED else Receipt.MEMORY_ONLY
    }

    private fun load(context: Context) {
        if (loaded) return
        AppLog.attach(context)
        current = File(context.filesDir, FILE).takeIf { it.isFile }?.let(::readFile)
        kept = current != null
        past = File(context.filesDir, DIR).listFiles { file -> !file.name.endsWith(TMP) }.orEmpty().mapNotNull(::readFile)
        loaded = true
        prune(context)
    }

    private fun readFile(file: File): StoredReport? = try {
        StoredReport.decode(file.readText())
    } catch (t: Throwable) {
        AppLog.warn("stored report unreadable", t)
        null
    }

    /** Adds [report] to the past runs. Two reports of one run become one: the later snapshot, with how the run ended. */
    private fun archive(context: Context, report: StoredReport): Boolean {
        val same = past.firstOrNull { nameOf(it) == nameOf(report) }
        val newer = listOfNotNull(same, report).maxBy { it.diagnostics.origin?.seq ?: 0 }
        val exits = listOfNotNull(report.diagnostics.exit, same?.diagnostics?.exit)
        val merged = newer.copy(diagnostics = newer.diagnostics.copy(exit = exits.firstOrNull { it is RunExit.Known } ?: exits.firstOrNull(), answers = null))
        past = past - setOfNotNull(same) + merged
        val stored = write(File(File(context.filesDir, DIR).apply { mkdirs() }, nameOf(merged)), merged)
        prune(context)
        return stored
    }

    private fun prune(context: Context, now: Long = System.currentTimeMillis()) {
        val kept = past.filter { it.receivedAt > now - KEEP_MS }.groupBy { it.diagnostics.process }.values.flatMap { of ->
            val newest = of.sortedByDescending { it.diagnostics.started ?: it.receivedAt }
            setOfNotNull(newest.first(), newest.firstOrNull { it.diagnostics.hasFault })
        }.sortedByDescending { it.diagnostics.started ?: it.receivedAt }
        val names = kept.mapTo(HashSet(), ::nameOf)
        for (file in File(context.filesDir, DIR).listFiles().orEmpty()) if (file.name !in names) file.delete()
        past = kept
    }

    /** The process is one of [Contract]'s, or what an older report calls itself, so it does not go into the name as it is. */
    private fun nameOf(report: StoredReport): String {
        val d = report.diagnostics
        return "${Integer.toHexString(d.process.hashCode())}-${d.origin?.run ?: "OLD${d.started ?: 0}"}"
    }

    private fun write(file: File, report: StoredReport): Boolean = try {
        val tmp = File(file.parentFile, file.name + TMP)
        tmp.writeText(report.encode())
        check(tmp.renameTo(file)) { "cannot replace the stored report" }
        true
    } catch (t: Throwable) {
        AppLog.warn("report not stored", t, EventCode.REPORT_NOT_STORED)
        false
    }

    private fun tell() {
        main.post { listeners.forEach { it() } }
    }

    private const val TMP = ".tmp"
}
