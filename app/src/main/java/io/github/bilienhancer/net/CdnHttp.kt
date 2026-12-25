package io.github.bilienhancer.net

import io.github.bilienhancer.core.CdnProbe
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** [CdnProbe] over [HttpURLConnection]. Nothing here logs, since a stream URL names the account it was issued to. */
class CdnHttp : CdnProbe {
    init {
        StrictTls.capture()
    }

    private val workers = Executors.newCachedThreadPool { task -> Thread(task, "BiliEnhancer-cdn").apply { isDaemon = true } }

    override fun fastest(urls: List<String>, bytes: Int, timeoutMs: Long): String? {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        val answers = LinkedBlockingQueue<Pair<String, Boolean>>()
        val over = AtomicBoolean()
        for (url in urls) workers.execute { answers.add(url to delivers(url, bytes, timeoutMs, over)) }
        try {
            repeat(urls.size) {
                val (url, delivered) = answers.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS) ?: return null
                if (delivered) return url
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            over.set(true)
        }
        return null
    }

    /** Whether the first [bytes] of [url], or all of a shorter file, arrive before the race is [over]. Reads no more than that. */
    private fun delivers(url: String, bytes: Int, timeoutMs: Long, over: AtomicBoolean): Boolean {
        var connection: HttpURLConnection? = null
        return try {
            val open = URL(url).openConnection() as HttpURLConnection
            connection = open
            StrictTls.protect(open)
            // Some mirrors hand the request to a third-party P2P node, which is not the node to pick.
            open.instanceFollowRedirects = false
            // Zero would wait forever.
            open.connectTimeout = timeoutMs.toInt().coerceAtLeast(1)
            open.readTimeout = open.connectTimeout
            open.setRequestProperty("User-Agent", USER_AGENT)
            open.setRequestProperty("Accept-Encoding", "identity")
            open.setRequestProperty("Range", "bytes=0-${bytes - 1}")
            if (open.responseCode != HttpURLConnection.HTTP_PARTIAL) return false
            // Not closed here, as that could read on, to keep the connection for reuse.
            val input = open.inputStream
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (total < bytes && !over.get()) {
                val n = input.read(buffer, 0, minOf(buffer.size, bytes - total))
                if (n < 0) break
                total += n
            }
            total == bytes || total > 0 && total.toLong() == open.contentLengthLong
        } catch (_: Throwable) {
            false
        } finally {
            connection?.disconnect()
        }
    }

    private companion object {
        /** What the host's player sends, so a node treats both alike. */
        const val USER_AGENT = "Bilibili Freedoooooom/MarkII"
    }
}
