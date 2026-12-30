package io.github.bilienhancer.hook

import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Hedge
import io.github.bilienhancer.core.HedgeAction
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.Reply
import io.github.bilienhancer.core.ServerRotation
import io.github.bilienhancer.core.SponsorApi
import io.github.bilienhancer.core.SponsorBlock
import io.github.bilienhancer.core.Thrown
import io.github.bilienhancer.core.Trail
import io.github.bilienhancer.core.VideoPage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * One GET of the BilibiliSponsorBlock reply for a hash prefix, hedged across servers with per-server backoff.
 * Blocks, so never call it on the main thread.
 */
internal object SponsorFetch {
    private val default = SponsorFetcher()

    fun get(bvid: String, page: VideoPage, log: Logger, operation: Int): String = default.get(bvid, page, log, operation)

    fun usePrimary(bvid: String) = default.usePrimary(bvid)
}

internal class SponsorFetcher(
    servers: List<String> = SponsorBlock.SERVERS,
    private val primary: String = SponsorBlock.PRIMARY_HINT,
    private val clock: () -> Long = System::currentTimeMillis,
    private val hedgeMs: Long = HEDGE_MS,
) {
    private val rotation = ServerRotation(servers)
    private val primaryUntil = object : LinkedHashMap<String, Long>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>) = size > MAX_PRIMARY_ENTRIES
    }

    /** Asks [primary] first for [bvid] during the mirror sync window after a submission. */
    fun usePrimary(bvid: String) {
        synchronized(primaryUntil) {
            primaryUntil[bvid] = clock() + PRIMARY_ONLY_MS
        }
    }

    private fun needsPrimary(bvid: String, now: Long): Boolean = synchronized(primaryUntil) {
        val until = primaryUntil[bvid] ?: return false
        if (now < until) return true
        primaryUntil.remove(bvid)
        false
    }

    /**
     * The bucket entries for the requested video, or `[]` when the video is absent. Starts with the healthiest preferred server and hedges up to
     * [MAX_IN_FLIGHT] concurrent requests (up to [MAX_ATTEMPTS] servers on failures), putting failing servers into
     * exponential backoff and cancelling slower in-flight attempts once a winner decides. Throws the last error when
     * all attempted servers fail. Each failure is noted under [operation].
     */
    fun get(bvid: String, page: VideoPage, log: Logger, operation: Int = 0): String {
        var retried = false
        if (needsPrimary(bvid, clock())) {
            // The mirrors may not have the submission yet, so they are asked only once the primary failed.
            try {
                return race(listOf(primary), bvid, page, log, operation, retried)
            } catch (e: InterruptedException) {
                throw e
            } catch (_: Exception) {
                retried = true
            }
        }
        return race(rotation.order(clock()).take(MAX_ATTEMPTS), bvid, page, log, operation, retried)
    }

    private fun race(candidates: List<String>, bvid: String, page: VideoPage, log: Logger, operation: Int, retried: Boolean): String {
        var failed = retried
        val hedge = Hedge(candidates, maxInFlight = MAX_IN_FLIGHT)
        val replies = LinkedBlockingQueue<Pair<String, Reply>>()
        val active = HashMap<String, Attempt>()
        var action = hedge.start()
        var deadline = System.nanoTime()
        try {
            while (true) {
                when (action) {
                    is HedgeAction.Launch -> {
                        val server = action.server
                        val attempt = Attempt(SponsorBlock.url(server, bvid), bvid, page)
                        active[server] = attempt
                        pool.execute { replies.put(server to attempt.run()) }
                        deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(hedgeMs)
                    }
                    is HedgeAction.Done -> {
                        if (action.server != candidates.first()) log.info("sponsor: server ${action.server}")
                        rotation.worked(action.server, prefer = action.found)
                        if (failed) Trail.note(Features.SPONSOR_SKIP, EventCode.SPONSOR_RECOVERED, operation = operation)
                        return action.body
                    }
                    is HedgeAction.Fail -> throw action.error
                    HedgeAction.Wait -> Unit
                }
                val reply = replies.poll(maxOf(deadline - System.nanoTime(), 0), TimeUnit.NANOSECONDS)
                if (reply == null) {
                    deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(hedgeMs)
                    action = hedge.hedgeTimer()
                } else {
                    val (server, outcome) = reply
                    active.remove(server)
                    when (outcome) {
                        is Reply.Failed -> {
                            rotation.failed(server, clock())
                            failed = true
                            Trail.note(Features.SPONSOR_SKIP, EventCode.SPONSOR_SERVER_FAILED, operation = operation)
                            log.info("sponsor: $server failed (${Thrown.describe(outcome.error)})")
                        }
                        is Reply.Found, is Reply.NoMatch, Reply.Empty -> rotation.worked(server, prefer = false)
                    }
                    action = hedge.replied(server, outcome)
                }
            }
        } finally {
            for (attempt in active.values) {
                attempt.markCancelled()
                pool.execute { attempt.disconnect() }
            }
        }
    }

    private class Attempt(private val url: String, private val bvid: String, private val page: VideoPage) {
        @Volatile private var cancelled = false
        @Volatile private var connection: HttpURLConnection? = null

        fun run(): Reply {
            if (cancelled) return Reply.Failed(IOException("cancelled"))
            var conn: HttpURLConnection? = null
            var keepAlive = false
            return try {
                conn = (URL(url).openConnection() as HttpURLConnection).also { connection = it }
                if (cancelled) return Reply.Failed(IOException("cancelled"))
                conn.connectTimeout = TIMEOUT_MS
                conn.readTimeout = TIMEOUT_MS
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("User-Agent", SponsorApi.DEFAULT_USER_AGENT)
                val code = conn.responseCode
                var drained = true
                val reply = when (code) {
                    200 -> SponsorBlock.pageReply(200, bvid, page) { conn.inputStream.use(::read) }
                    404 -> {
                        drained = drainSmall(conn.errorStream)
                        Reply.Empty
                    }
                    else -> Reply.of(code) { "" }
                }
                keepAlive = !cancelled && drained && reply !is Reply.Failed
                reply
            } catch (e: Exception) {
                Reply.Failed(e)
            } finally {
                connection = null
                if (!keepAlive) conn?.disconnect()
            }
        }

        fun markCancelled() {
            cancelled = true
        }

        fun disconnect() {
            try {
                connection?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    internal companion object {
        const val PRIMARY_ONLY_MS = 300_000L
        private const val MAX_PRIMARY_ENTRIES = 32
        private const val TIMEOUT_MS = 5_000
        private const val MAX_BYTES = 1 shl 20
        private const val MAX_DRAIN_BYTES = 4 * 1024
        private const val MAX_IN_FLIGHT = 3
        private const val MAX_ATTEMPTS = 6
        private const val HEDGE_MS = 1_500L

        private val pool = Executors.newCachedThreadPool { task -> Thread(task, "sponsor-fetch").apply { isDaemon = true } }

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

        private fun drainSmall(stream: InputStream?): Boolean {
            if (stream == null) return true
            return try {
                stream.use { input ->
                    val buffer = ByteArray(1024)
                    var total = 0
                    while (total <= MAX_DRAIN_BYTES) {
                        val n = input.read(buffer)
                        if (n < 0) return true
                        total += n
                    }
                    false
                }
            } catch (_: IOException) {
                false
            }
        }
    }
}
