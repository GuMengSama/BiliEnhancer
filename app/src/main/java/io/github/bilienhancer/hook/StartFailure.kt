package io.github.bilienhancer.hook

import android.os.Process
import android.os.SystemClock
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.Ids
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.Origin
import io.github.bilienhancer.core.Receipt
import io.github.bilienhancer.core.Thrown
import java.io.File

/** The module that runs in this process, for a report: the module app may have been updated since. */
internal const val RUNNING_MODULE = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ${BuildConfig.COMMIT}"

/** When this process started, in epoch milliseconds. */
internal fun processStarted(): Long = System.currentTimeMillis() - (SystemClock.uptimeMillis() - Process.getStartUptimeMillis())

/** Says that nothing of the module started in [process], without the runtime that sends the reports otherwise. */
internal class StartFailure(
    private val process: String,
    private val run: String,
    private val hostApk: String,
    private val faultFile: FaultFile?,
    private val hostVersion: () -> String?,
    private val send: (id: String, lines: List<String>) -> Receipt,
    private val started: Long = processStarted(),
    private val wait: (ms: Long) -> Unit = Thread::sleep,
) {
    /**
     * A subprocess leaves [error] for the main process, which reports for all. Blocks until the report is stored, refused or given
     * up, and then the file still has it for the next run.
     */
    fun tell(error: Throwable) {
        val report = Diagnostics(
            process, null, hostApk, "unknown", null, emptyList(), emptyList(), started, module = RUNNING_MODULE,
            thrown = listOf(Thrown.start("", error)), origin = Origin(run, Ids.next(), 1, System.currentTimeMillis()),
        )
        faultFile?.rotate(started)
        faultFile?.save(report)
        if (process != Contract.HOST_PACKAGE) return
        repeat(ATTEMPTS) {
            // The host has no application to send with this early.
            wait(HookScanner.STARTUP_DELAY_MS)
            val receipt = send(checkNotNull(report.origin).report, DiagnosticsCodec.encode(report.copy(host = hostVersion())))
            if (receipt == Receipt.STORED || receipt == Receipt.REJECTED) return
        }
    }

    companion object {
        private const val ATTEMPTS = 3

        /** Runs [tell] on a thread of its own. */
        fun report(log: Logger, process: String, run: String, hostApk: String, dataDir: String?, error: Throwable) {
            Thread({
                try {
                    val sender = ReportSender(log, ReportSender.Companion::currentApplication)
                    val faultFile = dataDir?.let { FaultFile(File(it, BlockFile.DIR), process, log) }
                    StartFailure(process, run, hostApk, faultFile, sender::hostVersion, { id, lines -> sender.send(id, lines) }).tell(error)
                } catch (t: Throwable) {
                    log.error("start failure not reported", t)
                }
            }, "BiliEnhancer-start-failure").apply { isDaemon = true }.start()
        }
    }
}
