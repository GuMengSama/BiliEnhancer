package io.github.bilienhancer.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.DiagnosticsCodec
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

data class StoredReport(val diagnostics: Diagnostics, val receivedAt: Long) {
    /** True when the host that sent this started before [time]: a module updated since cannot reach it until it restarts. */
    fun predates(time: Long): Boolean = diagnostics.started?.let { it < time } == true

    fun encode(): String = (listOf(receivedAt.toString()) + DiagnosticsCodec.encode(diagnostics)).joinToString("\n")

    companion object {
        fun decode(text: String): StoredReport? {
            val lines = text.split('\n')
            val receivedAt = lines.first().toLongOrNull() ?: return null
            return DiagnosticsCodec.decode(lines.drop(1))?.let { StoredReport(it, receivedAt) }
        }
    }
}

object ReportStore {
    private const val TAG = Contract.LOG_TAG
    private const val FILE = "report.txt"

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private var loaded = false
    private var current: StoredReport? = null

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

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
