package io.github.bilienhancer.hook

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.net.toUri
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.Write
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** A blocking way to ask the module app to save one setting. */
fun interface PutChannel {
    fun put(write: Write): PutResult
}

/**
 * Asks the module app's [ConfigProvider][Contract.CONFIG_AUTHORITY], because the host's remote preferences are read-only.
 * The reply says whether it was saved. Reaching the provider can fail, as when the system hides the module from the host.
 */
class ProviderChannel(private val context: () -> Context?) : PutChannel {
    override fun put(write: Write): PutResult {
        val app = context() ?: return PutResult(false, "哔哩哔哩尚未就绪")
        return try {
            val extras = Bundle()
            when (write) {
                is Write.Flag -> extras.putBoolean(Contract.EXTRA_VALUE, write.on)
                is Write.Number -> extras.putInt(Contract.EXTRA_VALUE, write.value)
                is Write.Text -> {
                    extras.putString(Contract.EXTRA_VALUE, write.text)
                    if (write.onlyIfUnset) extras.putBoolean(Contract.EXTRA_IF_EMPTY, true)
                }
            }
            val reply = app.contentResolver.call("content://${Contract.CONFIG_AUTHORITY}".toUri(), Contract.METHOD_PUT, write.key, extras)
                ?: return PutResult(false, "BiliEnhancer 没有回应")
            PutResult(
                reply.getBoolean(Contract.EXTRA_SAVED),
                reply.getString(Contract.EXTRA_REASON),
                reply.getString(Contract.EXTRA_KEPT),
            )
        } catch (t: Throwable) {
            PutResult(false, t.message ?: t.javaClass.simpleName)
        }
    }
}

/**
 * Sends writes one after another on a single background thread, as the provider call blocks, and hands each
 * result to [main], the thread the settings page lives on.
 */
class ConfigWriter(
    private val log: Logger,
    private val channel: PutChannel,
    private val background: Executor,
    private val main: Executor,
) {
    fun send(write: Write, done: (PutResult) -> Unit) {
        background.execute {
            val result = try {
                channel.put(write)
            } catch (t: Throwable) {
                log.warn("settings: put ${write.key} failed", t)
                PutResult(false, t.message ?: t.javaClass.simpleName)
            }
            main.execute { done(result) }
        }
    }

    companion object {
        /** The threads start on first use, so nothing in the host runs for a user who never opens the page. */
        fun forHost(log: Logger, channel: PutChannel): ConfigWriter {
            val background by lazy {
                Executors.newSingleThreadExecutor { task -> Thread(task, "BiliEnhancer-config").apply { isDaemon = true } }
            }
            val handler by lazy { Handler(Looper.getMainLooper()) }
            return ConfigWriter(log, channel, { background.execute(it) }, { handler.post(it) })
        }
    }
}
