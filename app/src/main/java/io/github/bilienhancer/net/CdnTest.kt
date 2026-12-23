package io.github.bilienhancer.net

import io.github.bilienhancer.core.CdnReport
import io.github.bilienhancer.core.ChoiceOption
import io.github.bilienhancer.core.NodeSpeed
import io.github.bilienhancer.core.StreamUrls
import io.github.bilienhancer.core.sampleIn
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import org.json.JSONException
import org.json.JSONObject

/** Measures how fast CDN nodes deliver a public video. The requests name no account. */
class CdnTest(private val api: String = "https://api.bilibili.com/x/player/playurl", private val limitMs: Int = 3_000) {
    /**
     * Tests [nodes] one at a time, so that none takes bandwidth from another. Blocks until all are, or until [stopped].
     * [show] gets the state at the start and after each step.
     */
    fun run(nodes: List<ChoiceOption>, stopped: () -> Boolean, show: (CdnReport) -> Unit) {
        var speeds = nodes.map { NodeSpeed(it) }
        show(CdnReport(RUNNING, speeds))
        val sample = SAMPLES.firstNotNullOfOrNull(::sample)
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

    private fun sample(video: String): StreamUrls? =
        try {
            request("$api?$video&qn=64&fnval=16") { connection ->
                sampleIn(JSONObject(connection.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)))
            }
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }

    /** The speed over the first [SAMPLE_BYTES] of [url], or over what arrives within [limitMs]. Zero when that is nothing. */
    private fun kbps(url: String, stopped: () -> Boolean): Int =
        try {
            request(url) { connection ->
                connection.setRequestProperty("Range", "bytes=0-${SAMPLE_BYTES - 1}")
                connection.connect()
                val start = System.nanoTime()
                val end = start + TimeUnit.MILLISECONDS.toNanos(limitMs.toLong())
                // A node that hands the request on, to a P2P node for one, is not the one that would be measured.
                if (connection.responseCode != HttpURLConnection.HTTP_PARTIAL) return@request 0
                var total = 0L
                connection.inputStream.use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (total < SAMPLE_BYTES && System.nanoTime() < end && !stopped()) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                    }
                }
                val seconds = (System.nanoTime() - start) / 1e9
                if (total == 0L) 0 else (total / 1024 / seconds).toInt().coerceAtLeast(1)
            }
        } catch (_: IOException) {
            0
        }

    private fun <T> request(url: String, use: (HttpURLConnection) -> T): T {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            StrictTls.protect(connection)
            connection.instanceFollowRedirects = false
            connection.connectTimeout = limitMs
            connection.readTimeout = limitMs
            // The nodes refuse a web video's address without these two.
            connection.setRequestProperty("Referer", "https://www.bilibili.com/")
            connection.setRequestProperty("User-Agent", BiliWebHttp.USER_AGENT)
            connection.setRequestProperty("Accept-Encoding", "identity")
            return use(connection)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val RUNNING = "正在测速…"

        /** Of less, most of the time goes to the first round trips, which says little about the bandwidth. */
        const val SAMPLE_BYTES = 2 * 1024 * 1024

        /** Every node served both on 2026-12-23. The second is for when the first is taken down. */
        val SAMPLES = listOf("avid=355749246&cid=1115447032", "avid=170001&cid=279786")
    }
}
