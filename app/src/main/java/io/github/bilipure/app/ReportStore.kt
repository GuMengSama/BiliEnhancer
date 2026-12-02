package io.github.bilipure.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.bilipure.core.Contract
import io.github.bilipure.core.Diagnostics
import io.github.bilipure.core.DiagnosticsCodec
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** The last report the host pushed, and when it arrived. */
data class StoredReport(val diagnostics: Diagnostics, val receivedAt: Long) {
    /** The arrival time in milliseconds on the first line, then the codec's lines. */
    fun encode(): String = (listOf(receivedAt.toString()) + DiagnosticsCodec.encode(diagnostics)).joinToString("\n")

    companion object {
        /** Null for text that is not an [encode] result of this codec version. */
        fun decode(text: String): StoredReport? {
            val lines = text.split('\n')
            val receivedAt = lines.first().toLongOrNull() ?: return null
            return DiagnosticsCodec.decode(lines.drop(1))?.let { StoredReport(it, receivedAt) }
        }
    }
}

/** Keeps the last [StoredReport] in one file of the app's own storage, so it outlives the process. */
object ReportStore {
    private const val TAG = Contract.LOG_TAG
    private const val FILE = "report.txt"

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private var loaded = false
    private var current: StoredReport? = null

    /** [listener] runs on the main thread after every [put]. */
    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    /** Null when the host has not reported yet, or the file is not a report of this version. */
    @Synchronized
    fun read(context: Context): StoredReport? {
        if (!loaded) {
            current = try {
                File(context.filesDir, FILE).takeIf { it.isFile }?.readText()?.let(StoredReport::decode)
            } catch (t: Throwable) {
                Log.w(TAG, "stored report unreadable", t)
                null
            }
            loaded = true
        }
        return current
    }

    @Synchronized
    fun put(context: Context, diagnostics: Diagnostics, receivedAt: Long = System.currentTimeMillis()) {
        val report = StoredReport(diagnostics, receivedAt)
        current = report
        loaded = true
        try {
            val file = File(context.filesDir, FILE)
            val tmp = File(context.filesDir, "$FILE.tmp")
            tmp.writeText(report.encode())
            check(tmp.renameTo(file)) { "cannot replace $file" }
        } catch (t: Throwable) {
            Log.w(TAG, "report not stored", t)
        }
        main.post { listeners.forEach { it() } }
    }
}
