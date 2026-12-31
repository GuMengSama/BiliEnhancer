package io.github.bilienhancer.hook

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.net.toUri
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.DiagnosticSink
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.EventSource
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.Write
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** A blocking way to ask the module app to save one setting. It throws when the module app does not answer. */
fun interface PutChannel {
    fun put(write: Write): PutResult
}

/**
 * Asks the module app's [ConfigProvider][Contract.CONFIG_AUTHORITY], because the host's remote preferences are read-only.
 * The reply says whether it was saved. Reaching the provider throws when the system hides the module from the host or does not
 * let the host start it.
 */
class ProviderChannel(private val context: () -> Context?) : PutChannel {
    override fun put(write: Write): PutResult {
        val app = checkNotNull(context()) { "no application yet" }
        val extras = Bundle()
        when (write) {
            is Write.Flag -> extras.putBoolean(Contract.EXTRA_VALUE, write.on)
            is Write.Number -> extras.putInt(Contract.EXTRA_VALUE, write.value)
            is Write.Text -> {
                extras.putString(Contract.EXTRA_VALUE, write.text)
                if (write.onlyIfUnset) extras.putBoolean(Contract.EXTRA_IF_EMPTY, true)
            }
        }
        val reply = checkNotNull(
            app.contentResolver.call("content://${Contract.CONFIG_AUTHORITY}".toUri(), Contract.METHOD_PUT, write.key, extras),
        ) { "no reply from ${Contract.CONFIG_AUTHORITY}" }
        return PutResult(
            reply.getBoolean(Contract.EXTRA_SAVED),
            reply.getString(Contract.EXTRA_REASON),
            reply.getString(Contract.EXTRA_KEPT),
        )
    }
}

/**
 * Sends writes one after another on a single background thread, as the provider call blocks, and hands each
 * result to [main], the thread the settings page lives on. [sink] hears of a write the module app did not answer, as the
 * module app cannot log that one itself.
 */
class ConfigWriter(
    private val log: Logger,
    private val channel: PutChannel,
    private val background: Executor,
    private val main: Executor,
    private val sink: DiagnosticSink = DiagnosticSink.NONE,
) {
    /** Tells the task of the last [afterWrites] from one that was replaced or cancelled. Only on [main]. */
    private var awaited = 0

    fun send(write: Write, done: (PutResult) -> Unit) {
        background.execute {
            val result = try {
                channel.put(write)
            } catch (t: Throwable) {
                log.warn("settings: put ${write.key} failed", t)
                sink.emit(EventCode.CONFIG_NOT_DELIVERED, EventSource(), t)
                // Android gave no provider: it does not let the host reach the module app, or the module app failed or was too slow to start.
                // Anything else happened on the way or over there.
                if (t is IllegalArgumentException) PutResult(false, UNREACHABLE_REASON, unreachable = true) else PutResult(false, NO_ANSWER_REASON)
            }
            main.execute { done(result) }
        }
    }

    /**
     * Runs [task] on [main] in one go once every write sent before it is answered, and hands what it throws to [failed].
     * It takes the place of a task that still waits. Call it on [main].
     */
    fun afterWrites(failed: (Throwable) -> Unit = {}, task: () -> Unit) {
        val own = ++awaited
        background.execute {
            main.execute {
                if (own != awaited) return@execute log.info("settings: a task after the writes was replaced or cancelled")
                try {
                    task()
                } catch (t: Throwable) {
                    log.warn("settings: a task after the writes failed", t)
                    failed(t)
                }
            }
        }
    }

    /** Leaves out the task that still waits, for a page that tells the user a change was not saved and must stay. Call it on [main]. */
    fun cancelAwaited() {
        awaited++
    }

    companion object {
        const val UNREACHABLE_REASON = "哔哩哔哩连不上 BiliEnhancer"
        const val NO_ANSWER_REASON = "没有收到 BiliEnhancer 的保存确认"

        /** The thread starts on first use. */
        fun forHost(log: Logger, channel: PutChannel, sink: DiagnosticSink): ConfigWriter {
            val background by lazy {
                Executors.newSingleThreadExecutor { task -> Thread(task, "BiliEnhancer-config").apply { isDaemon = true } }
            }
            val handler by lazy { Handler(Looper.getMainLooper()) }
            return ConfigWriter(log, channel, { background.execute(it) }, { handler.post(it) }, sink)
        }
    }
}
