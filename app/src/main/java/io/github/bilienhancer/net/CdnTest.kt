package io.github.bilienhancer.net

import io.github.bilienhancer.core.CdnReport
import io.github.bilienhancer.core.ChoiceOption
import io.github.bilienhancer.core.NodeSpeed
import io.github.bilienhancer.core.StreamUrls
import io.github.bilienhancer.core.sampleIn
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import org.json.JSONException
import org.json.JSONObject

/**
 * Measures how fast CDN nodes deliver a public video. The requests name no account. Each may take [limitMs], from the name
 * lookup to the last byte. [now] is in nanoseconds.
 */
class CdnTest(
    private val api: String = "https://api.bilibili.com/x/player/playurl",
    private val limitMs: Int = 3_000,
    private val now: () -> Long = System::nanoTime,
) {
    /**
     * Tests [nodes] one at a time, so that none takes bandwidth from another. Blocks until all are, or until just after
     * [stopped]. [show] gets the state at the start and after each step, on the calling thread, and nothing once [stopped].
     */
    fun run(nodes: List<ChoiceOption>, stopped: () -> Boolean, show: (CdnReport) -> Unit) {
        if (stopped()) return
        var speeds = nodes.map { NodeSpeed(it) }
        show(CdnReport(RUNNING, speeds))
        val sample = SAMPLES.firstNotNullOfOrNull { if (stopped()) null else sample(it, stopped) }
        if (stopped()) return
        if (sample == null) {
            show(CdnReport("测速失败，获取不到测试视频", emptyList()))
            return
        }
        for (node in nodes) {
            if (stopped()) return
            val kbps = sample.on(node.key)?.let { kbps(it, stopped) } ?: 0
            if (stopped()) return
            speeds = speeds.map { if (it.node == node) it.copy(kbps = kbps) else it }.sortedByDescending { it.kbps ?: -1 }
            val status = when {
                speeds.any { it.kbps == null } -> RUNNING
                speeds.any { it.kbps != 0 } -> "测速完成，点节点选用"
                else -> "测速失败，所有节点都没有返回数据"
            }
            show(CdnReport(status, speeds))
        }
    }

    /** Null as well when the reply is cut short by a limit, as it is no JSON then. */
    private fun sample(video: String, stopped: () -> Boolean): StreamUrls? {
        val reply = ByteArrayOutputStream()
        get("$api?$video&qn=64&fnval=16", HttpURLConnection.HTTP_OK, REPLY_BYTES, stopped) { buffer, n -> reply.write(buffer, 0, n) }
        return try {
            sampleIn(JSONObject(reply.toByteArray().toString(Charsets.UTF_8)))
        } catch (_: JSONException) {
            null
        }
    }

    /** The speed over the first [SAMPLE_BYTES] of [url], or over what arrives within [limitMs]. Zero when that is nothing. */
    private fun kbps(url: String, stopped: () -> Boolean): Int {
        val total = AtomicLong()
        // A node that hands the request on, to a P2P node for one, is not the one that would be measured.
        val nanos = get(url, HttpURLConnection.HTTP_PARTIAL, SAMPLE_BYTES, stopped) { _, n -> total.addAndGet(n.toLong()) }
        val bytes = total.get()
        return if (bytes == 0L) 0 else (bytes / 1024 / (nanos / 1e9)).toInt().coerceAtLeast(1)
    }

    /**
     * Gives [take] the first [max] bytes of [url], if it replies with [status], until [limitMs] is over or [stopped]. Returns
     * the time that took in nanoseconds, without the connecting. What fails just ends it.
     *
     * The socket timeouts cover one step each, and none covers DNS, so the request has a thread of its own and this one holds
     * the limit.
     */
    private fun get(url: String, status: Int, max: Int, stopped: () -> Boolean, take: (ByteArray, Int) -> Unit): Long {
        val deadline = now() + TimeUnit.MILLISECONDS.toNanos(limitMs.toLong())
        val connection = open(url)
        if (status == HttpURLConnection.HTTP_PARTIAL) connection.setRequestProperty("Range", "bytes=0-${max - 1}")
        val connected = AtomicLong()
        val over = AtomicBoolean()
        val request = thread(isDaemon = true, name = "BiliEnhancer-cdn-request") {
            try {
                connection.connect()
                connected.set(now())
                // Hanging up does nothing before there is a connection, so a late one has to end here.
                if (over.get() || connection.responseCode != status) return@thread
                connection.inputStream.use { input ->
                    val buffer = ByteArray(16 * 1024)
                    var left = max
                    while (left > 0) {
                        val n = input.read(buffer, 0, minOf(buffer.size, left))
                        if (n < 0 || over.get()) break
                        take(buffer, n)
                        left -= n
                    }
                    // Closing the stream first could read on, to keep the connection for reuse.
                    hangUp(connection)
                }
            } catch (_: Exception) {
                // Not only an IOException: the connection may be closed at any point by the other thread.
            } finally {
                hangUp(connection)
            }
        }
        while (request.isAlive && !stopped()) {
            val left = deadline - now()
            if (left <= 0) break
            request.join(TimeUnit.NANOSECONDS.toMillis(left).coerceIn(1, POLL_MS))
        }
        val end = now()
        if (request.isAlive) {
            over.set(true)
            // On a thread of its own, as some implementations wait for a read under way.
            thread(isDaemon = true, name = "BiliEnhancer-cdn-close") { hangUp(connection) }
            // The next request must not share the bandwidth. One still looking up its host uses none, and may take long to end.
            if (!stopped()) request.join(CLOSE_MS)
        }
        return end - connected.get()
    }

    private fun open(url: String): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        StrictTls.protect(connection)
        connection.instanceFollowRedirects = false
        connection.connectTimeout = limitMs
        connection.readTimeout = limitMs
        // The nodes refuse a web video's address without these two.
        connection.setRequestProperty("Referer", "https://www.bilibili.com/")
        connection.setRequestProperty("User-Agent", BiliWebHttp.USER_AGENT)
        connection.setRequestProperty("Accept-Encoding", "identity")
        return connection
    }

    private fun hangUp(connection: HttpURLConnection) {
        try {
            connection.disconnect()
        } catch (_: Exception) {
            // The other thread was closing it too.
        }
    }

    private companion object {
        const val RUNNING = "正在测速…"

        /** Of less, most of the time goes to the first round trips, which says little about the bandwidth. */
        const val SAMPLE_BYTES = 2 * 1024 * 1024

        /** Many times what the address of a video takes. */
        const val REPLY_BYTES = 512 * 1024

        /** How often to look whether the person closed the test. */
        const val POLL_MS = 50L

        /** Closing a socket takes far less. */
        const val CLOSE_MS = 100L

        /** Every node served both on 2026-12-23. The second is for when the first is taken down. */
        val SAMPLES = listOf("avid=355749246&cid=1115447032", "avid=170001&cid=279786")
    }
}
