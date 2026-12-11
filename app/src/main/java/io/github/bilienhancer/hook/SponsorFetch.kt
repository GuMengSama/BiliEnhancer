package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Hedge
import io.github.bilienhancer.core.HedgeAction
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.Reply
import io.github.bilienhancer.core.ServerRotation
import io.github.bilienhancer.core.SponsorBlock
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** One GET of the BilibiliSponsorBlock reply for a hash prefix, hedged across servers. Blocks, so never call it on the main thread. */
internal object SponsorFetch {
    private const val TIMEOUT_MS = 5_000
    private const val MAX_BYTES = 1 shl 20
    private const val MAX_PARALLEL = 3
    private const val HEDGE_MS = 1_500L

    private val rotation = ServerRotation(SponsorBlock.SERVERS)
    private val pool = Executors.newCachedThreadPool { task -> Thread(task, "sponsor-fetch").apply { isDaemon = true } }

    /**
     * The reply text, `[]` when nothing is marked. Asks the server that answered last; asks the next of the first
     * [MAX_PARALLEL] only when there is no decision within [HEDGE_MS] or a request fails (see [Hedge]). Throws the last
     * error when all fail. Logs the server that answered when it is not the first asked.
     */
    fun get(bvid: String, log: Logger): String {
        val candidates = rotation.order().take(MAX_PARALLEL)
        val hedge = Hedge(candidates)
        val replies = LinkedBlockingQueue<Pair<String, Reply>>()
        var action = hedge.start()
        var deadline = System.nanoTime()
        while (true) {
            when (action) {
                is HedgeAction.Launch -> {
                    val server = action.server
                    pool.execute { replies.put(server to request(SponsorBlock.url(server, bvid))) }
                    deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(HEDGE_MS)
                }
                is HedgeAction.Done -> {
                    if (action.server != candidates.first()) log.info("sponsor: server ${action.server}")
                    rotation.worked(action.server)
                    return action.body
                }
                is HedgeAction.Fail -> throw action.error
                HedgeAction.Wait -> Unit
            }
            val reply = replies.poll(maxOf(deadline - System.nanoTime(), 0), TimeUnit.NANOSECONDS)
            if (reply == null) {
                deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(HEDGE_MS)
                action = hedge.hedgeTimer()
            } else {
                action = hedge.replied(reply.first, reply.second)
            }
        }
    }

    private fun request(url: String): Reply {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/json")
            Reply.of(connection.responseCode) { connection.inputStream.use { read(it) } }
        } catch (e: Exception) {
            Reply.Failed(e)
        } finally {
            connection?.disconnect()
        }
    }

    private fun read(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_BYTES) throw IOException("reply over $MAX_BYTES bytes")
        }
        return out.toString(Charsets.UTF_8.name())
    }
}
