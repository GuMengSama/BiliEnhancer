package io.github.bilienhancer.app

import android.content.Context
import android.os.SystemClock
import android.util.Log
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.EventLog
import io.github.bilienhancer.core.EventRecord
import io.github.bilienhancer.core.EventSource
import io.github.bilienhancer.core.Redact
import io.github.bilienhancer.core.Thrown
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The module app's log, under the same rules as the host's. What it did wrong with the framework link, a scan or a report is kept in a
 * file too, so that there is something to tell when Bilibili never sent a report.
 */
object AppLog {
    private const val TAG = Contract.LOG_TAG
    private const val FILE = "app-events.txt"
    private const val KEEP_MS = 48 * 3_600_000L
    private const val BATCH_MS = 1000L

    /** What went wrong in one run of the module app that started at [started], in epoch milliseconds. */
    class Run(val started: Long, val events: List<EventRecord>)

    private val began = SystemClock.elapsedRealtime()
    private val started = System.currentTimeMillis()
    private val events = EventLog({ SystemClock.elapsedRealtime() - began }).apply { onChange = { saveSoon() } }
    private val due = AtomicBoolean()
    private val writer by lazy { Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "BiliEnhancer-events").apply { isDaemon = true } } }

    @Volatile private var file: File? = null
    @Volatile private var before: Run? = null
    @Volatile private var beforeUntil = 0L

    /** Call it when the process starts. The run before stays readable until it is two days old. */
    fun attach(context: Context) {
        if (file != null) return
        val own = File(context.filesDir, FILE)
        before = try {
            beforeUntil = own.lastModified() + KEEP_MS
            own.takeIf { it.isFile && beforeUntil > System.currentTimeMillis() }?.readLines()?.let(DiagnosticsCodec::decode)?.let { Run(it.started ?: 0, it.events) }
        } catch (t: Throwable) {
            Log.w(TAG, "events unreadable: ${Thrown.describe(t)}")
            null
        }
        file = own
    }

    /** The last run with an event, then this one. */
    fun runs(): List<Run> = listOfNotNull(before?.takeIf { beforeUntil > System.currentTimeMillis() }, Run(started, events.records())).filter { it.events.isNotEmpty() }

    fun info(message: String) {
        Log.i(TAG, if (BuildConfig.DEBUG || !Redact.mayIdentify(message)) message else Redact.text(message))
    }

    /** With a [code] it is kept for feedback as well. */
    fun warn(message: String, error: Throwable? = null, code: EventCode? = null, point: String? = null) {
        if (code != null) events.emit(code, EventSource(point = point), error)
        if (BuildConfig.DEBUG) {
            Log.w(TAG, message, error)
            return
        }
        val line = Redact.text(message)
        Log.w(TAG, if (error == null) line else (listOf("$line: ${Thrown.describe(error)}") + Thrown.trace(error)).joinToString("\n\t"))
    }

    fun event(code: EventCode, point: String? = null) = events.emit(code, EventSource(point = point), null)

    private fun saveSoon() {
        val target = file ?: return
        if (!due.compareAndSet(false, true)) return
        writer.schedule({
            due.set(false)
            try {
                val report = Diagnostics(Contract.MODULE_PACKAGE, null, null, "", null, emptyList(), emptyList(), started = started, events = events.records())
                val tmp = File(target.parentFile, "$FILE.tmp")
                tmp.writeText(DiagnosticsCodec.encode(report).joinToString("\n"))
                check(tmp.renameTo(target)) { "cannot replace the events" }
            } catch (t: Throwable) {
                // Not an event: writing it down would fail the same way.
                Log.w(TAG, "events not stored: ${Thrown.describe(t)}")
            }
        }, BATCH_MS, TimeUnit.MILLISECONDS)
    }
}
