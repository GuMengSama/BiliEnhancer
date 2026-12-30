package io.github.bilienhancer.app

import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.bilienhancer.R
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Writes the one log to a document the person picks. Create it with the activity, which its picker needs. While they pick,
 * it [ask]s Bilibili for what it has now, and [withdraw]s that once it is answered or no longer waited for.
 */
class LogExport(
    private val activity: ComponentActivity,
    private val link: () -> Link,
    private val ask: (nonce: String) -> Unit,
    private val withdraw: () -> Unit,
) {
    /** From the tap until the log is written or given up. */
    var busy by mutableStateOf(false)
        private set

    private val main = Handler(Looper.getMainLooper())
    private var nonce: String? = null
    private var asked: Asked? = null
    private var answer: StoredReport? = null
    private var target: Uri? = null

    private val onReport = {
        val report = ReportStore.read(activity)
        if (nonce != null && report?.diagnostics?.answers == nonce) {
            answer = report
            settle(Asked.ANSWERED)
        }
    }
    private val onTimeout = Runnable { settle(if (link() is Link.Connected) Asked.NO_ANSWER else Asked.OFFLINE) }

    private val create = activity.registerForActivityResult(CreateDocument("text/plain")) { uri ->
        if (uri == null) return@registerForActivityResult stop()
        // The activity that opened the picker may be gone, and what it asked for with it.
        if (!busy) begin()
        target = uri
        write()
    }

    fun start() {
        if (busy) return
        begin()
        if (link() !is Link.Connected) settle(Asked.OFFLINE)
        try {
            create.launch(LogText.fileName(System.currentTimeMillis()))
        } catch (_: ActivityNotFoundException) {
            stop()
            toast(activity.getString(R.string.export_failed, activity.getString(R.string.no_file_picker)))
        }
    }

    /** The framework did not take request [of]. */
    fun notSent(of: String) {
        if (nonce == of) settle(Asked.NOT_SENT)
    }

    fun stop() {
        // Once the picker created the document, even a recreation during the wait must finish writing it.
        settle(if (target != null) Asked.NO_ANSWER else null)
        answer = null
        busy = false
    }

    private fun begin() {
        busy = true
        asked = null
        answer = null
        target = null
        ReportStore.addListener(onReport)
        main.postDelayed(onTimeout, WAIT_MS)
        if (link() is Link.Connected) nonce = UUID.randomUUID().toString().also(ask)
    }

    private fun settle(how: Asked?) {
        main.removeCallbacks(onTimeout)
        ReportStore.removeListener(onReport)
        if (nonce != null) withdraw()
        nonce = null
        asked = how
        write()
    }

    /** Once there is a place for it and it is known what the snapshot in it is. */
    private fun write() {
        val uri = target ?: return
        val asked = asked ?: return
        target = null
        val matched = answer
        answer = null
        val app = activity.applicationContext
        val link = link()
        worker.execute {
            val told = try {
                val (current, past) = ReportStore.snapshot(app)
                val status = if (asked == Asked.ANSWERED && matched !== current) Asked.REPLACED else asked
                val text = LogText.of(LogSource(System.currentTimeMillis(), link, status, current, past, AppLog.runs()))
                val out = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("无法打开文件")
                out.use { it.write(text.toByteArray()) }
                app.getString(R.string.log_done)
            } catch (t: Throwable) {
                AppLog.warn("log not written", t)
                app.getString(R.string.export_failed, t.message ?: t.javaClass.simpleName)
            }
            main.post {
                busy = false
                toast(told)
            }
        }
    }

    private fun toast(text: String) = Toast.makeText(activity.applicationContext, text, Toast.LENGTH_LONG).show()

    private companion object {
        /** Longer than Bilibili takes when it runs, and short enough to wait for when it does not. */
        const val WAIT_MS = 2500L

        /** Outlives the activity, so that a turn of the screen does not leave half a log. */
        val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "BiliEnhancer-log").apply { isDaemon = true } }
    }
}
