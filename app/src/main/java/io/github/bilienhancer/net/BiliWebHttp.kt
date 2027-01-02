package io.github.bilienhancer.net

import io.github.bilienhancer.core.AiSummary
import io.github.bilienhancer.core.CapturedVideoMeta
import io.github.bilienhancer.core.DownloadOption
import io.github.bilienhancer.core.OriginalVideoCard
import io.github.bilienhancer.core.RecommendationDetails
import io.github.bilienhancer.core.RecommendationQuery
import io.github.bilienhancer.core.VideoToolsCodec
import io.github.bilienhancer.core.WbiKey
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

/** Thrown when a user cancels an active media download. */
class DownloadCancelledException : IOException("已取消下载")

/**
 * Cancellation token for [BiliWebHttp.downloadStream]. [cancel] also disconnects every tracked connection, so a
 * download blocked in `read()` or `responseCode` on a stalled socket stops at once instead of waiting for a timeout.
 */
class DownloadCancelHandle {
    private val cancelled = AtomicBoolean(false)
    private val active = LinkedHashSet<HttpURLConnection>()

    fun isCancelled(): Boolean = cancelled.get()

    /** Marks cancelled and disconnects active connections off the calling thread (safe to call from the UI thread). */
    fun cancel() {
        if (!cancelled.compareAndSet(false, true)) return
        disconnectAsync(synchronized(active) { active.toList() })
    }

    /** Registers [conn] until the returned handle closes. A connection tracked after [cancel] is disconnected at once. */
    internal fun track(conn: HttpURLConnection): AutoCloseable {
        synchronized(active) { active.add(conn) }
        if (cancelled.get()) disconnectAsync(listOf(conn))
        return AutoCloseable { synchronized(active) { active.remove(conn) } }
    }

    private fun disconnectAsync(conns: List<HttpURLConnection>) {
        if (conns.isEmpty()) return
        // disconnect() may close a TLS socket, which is network I/O and forbidden on the Android main thread.
        val worker = Thread({
            for (conn in conns) {
                try {
                    conn.disconnect()
                } catch (_: Exception) {
                    // Already closed or never connected.
                }
            }
        }, "BiliEnhancer-download-cancel")
        worker.isDaemon = true
        worker.start()
    }
}

/**
 * Outbound HTTP client for Bilibili web endpoints used by Video Tools (view metadata, WBI playurl, AI summary,
 * cover download, and DASH media stream downloads). Kept in `net/` alongside [SponsorHttp] so `core/` stays
 * free of blocking network I/O and zero third-party HTTP libraries enter the host DEX.
 */
object BiliWebHttp {
    private const val NAV_URL = "https://api.bilibili.com/x/web-interface/nav"
    private const val VIEW_URL = "https://api.bilibili.com/x/web-interface/view?bvid="
    private const val WBI_PLAYURL_URL = "https://api.bilibili.com/x/player/wbi/playurl"
    private const val LEGACY_PLAYURL_URL = "https://api.bilibili.com/x/player/playurl"
    private const val CONCLUSION_URL = "https://api.bilibili.com/x/web-interface/view/conclusion/get"
    private const val REFERER = "https://www.bilibili.com/"
    internal const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val API_TIMEOUT_MS = 12_000
    private const val STREAM_CONNECT_TIMEOUT_MS = 15_000
    private const val STREAM_READ_TIMEOUT_MS = 30_000
    private const val STREAM_BUFFER_BYTES = 128 * 1024
    private const val PROGRESS_INTERVAL_NS = 100_000_000L
    private const val MAX_JSON_BYTES = 2 * 1024 * 1024
    private const val MAX_COVER_BYTES = 16 * 1024 * 1024
    private const val WBI_KEEP_NS = 3_600_000_000_000L

    /** Counts the bytes of a download, and tells [report] the percentage of [total] now and then. It is -1 when the server gave no total. */
    private class Progress(private val total: Long, private val report: (percent: Int) -> Unit) {
        var done = 0L
            private set
        private var toldNs: Long? = null

        fun add(bytes: Int) {
            done += bytes
            val now = System.nanoTime()
            val isDue = toldNs?.let { now - it >= PROGRESS_INTERVAL_NS } ?: true
            if (!isDue && done != total) return
            toldNs = now
            report(if (total > 0L) (done * 100 / total).toInt().coerceAtMost(100) else -1)
        }
    }

    private class HeldKey(val key: WbiKey, val sinceNs: Long)

    @Volatile private var wbiKey: HeldKey? = null

    /** A bounded GET's outcome: the body, or why there is none (HTTP status, timeout, I/O error). */
    private sealed interface HttpBytesResult {
        class Ok(val bytes: ByteArray) : HttpBytesResult {
            fun text(): String = bytes.toString(Charsets.UTF_8)
        }

        class Failure(val reason: String, val status: Int? = null) : HttpBytesResult
    }

    internal class RateLimited : IOException()

    /** The public view reply serves both the publication date filter and original card restoration. */
    internal fun recommendationDetails(query: RecommendationQuery): RecommendationDetails? {
        val path = when (query) {
            is RecommendationQuery.Uploader -> "card?mid=${query.mid}"
            is RecommendationQuery.Video -> "view?aid=${query.aid}"
            is RecommendationQuery.Detail -> "view/detail?aid=${query.aid}"
        }
        return when (val reply = getBytes("https://api.bilibili.com/x/web-interface/$path", "", MAX_JSON_BYTES, timeoutMs = 800)) {
            is HttpBytesResult.Ok -> parseRecommendationDetails(query, reply.text())
            is HttpBytesResult.Failure -> if (reply.status == 412 || reply.status == 429) throw RateLimited() else null
        }
    }

    internal fun parseRecommendationDetails(query: RecommendationQuery, text: String): RecommendationDetails? {
        val reply = runCatching { JSONObject(text) }.getOrNull() ?: return null
        when (reply.optInt("code", -1)) {
            0 -> Unit
            -412, -799 -> throw RateLimited()
            else -> return null
        }
        val data = reply.optJSONObject("data") ?: return null
        fun JSONObject.level() = optJSONObject("level_info")?.optInt("current_level", -1)?.takeIf { it in 0..6 }
        fun JSONObject.published() = optLong("pubdate").takeIf { it > 0 }
        return when (query) {
            is RecommendationQuery.Uploader -> {
                val card = data.optJSONObject("card") ?: return null
                if (card.optLong("mid") != query.mid) return null
                RecommendationDetails(card.level() ?: return null, null)
            }
            is RecommendationQuery.Video -> {
                if (data.optLong("aid") != query.aid) return null
                val title = (data.opt("title") as? String)?.takeIf { it.isNotBlank() }
                val pic = (data.opt("pic") as? String)?.trim()
                val original = if (title != null && pic != null && COVER_URL.matches(pic)) {
                    OriginalVideoCard(title, VideoToolsCodec.fullSizeCover(pic))
                } else null
                RecommendationDetails(null, data.published(), original).takeIf { it.published != null || it.original != null }
            }
            is RecommendationQuery.Detail -> {
                val view = data.optJSONObject("View") ?: return null
                if (view.optLong("aid") != query.aid) return null
                val level = data.optJSONObject("Card")?.optJSONObject("card")?.level()
                RecommendationDetails(level, view.published()).takeIf { it.level != null || it.published != null }
            }
        }
    }

    private val COVER_URL = Regex("""(?:https?:)?//[\w.-]+\.hdslb\.com/bfs/\S+""")

    fun fetchViewMeta(bvid: String, cookies: String): CapturedVideoMeta? {
        val res = getBytes("$VIEW_URL$bvid", cookies, MAX_JSON_BYTES) as? HttpBytesResult.Ok ?: return null
        return VideoToolsCodec.parseWebViewMeta(res.text())
    }

    /**
     * Fetches DASH download tiers up to 8K (`qn=127`, `fnval=4048`, `fourk=1`).
     * Uses WBI-signed `/x/player/wbi/playurl` first and falls back to `/x/player/playurl` if WBI fails.
     * When both fail, the error names both causes.
     */
    fun fetchPlayUrlOptions(bvid: String, cid: Long, cookies: String): Result<List<DownloadOption>> {
        val params = mapOf(
            "bvid" to bvid,
            "cid" to cid.toString(),
            "qn" to VideoToolsCodec.MAX_QN.toString(),
            "fnver" to "0",
            "fnval" to VideoToolsCodec.MAX_FNVAL.toString(),
            "fourk" to "1",
        )
        val wbiError = when (val wbi = getWbiSigned(WBI_PLAYURL_URL, params, cookies)) {
            is HttpBytesResult.Ok -> {
                val parsed = VideoToolsCodec.parsePlayUrlOptions(wbi.text())
                if (parsed.isSuccess) return parsed
                parsed.exceptionOrNull()?.message ?: "解析失败"
            }
            is HttpBytesResult.Failure -> wbi.reason
        }
        val legacyUrl = "$LEGACY_PLAYURL_URL?bvid=$bvid&cid=$cid&platform=web&qn=${VideoToolsCodec.MAX_QN}" +
            "&fnver=0&fnval=${VideoToolsCodec.MAX_FNVAL}&fourk=1"
        val legacyError = when (val legacy = getBytes(legacyUrl, cookies, MAX_JSON_BYTES)) {
            is HttpBytesResult.Ok -> {
                val parsed = VideoToolsCodec.parsePlayUrlOptions(legacy.text())
                if (parsed.isSuccess) return parsed
                parsed.exceptionOrNull()?.message ?: "解析失败"
            }
            is HttpBytesResult.Failure -> legacy.reason
        }
        return Result.failure(IOException("获取播放流失败：$legacyError（WBI 接口：$wbiError）"))
    }

    /** Bilibili's AI summary of page [cid] of [bvid], a video by [upMid]. The site only answers a signed-in account. */
    fun fetchAiSummary(bvid: String, cid: Long, upMid: Long, cookies: String): Result<AiSummary> {
        val query = mapOf("bvid" to bvid, "cid" to "$cid", "up_mid" to "$upMid")
        return when (val reply = getWbiSigned(CONCLUSION_URL, query, cookies)) {
            is HttpBytesResult.Ok -> AiSummary.parse(reply.text())
            is HttpBytesResult.Failure -> Result.failure(IOException("没有拿到 AI 总结：${reply.reason}"))
        }
    }

    fun downloadCover(url: String): ByteArray? =
        (getBytes(url, cookies = "", maxBytes = MAX_COVER_BYTES) as? HttpBytesResult.Ok)?.bytes

    /**
     * Downloads a DASH media stream into [dest], failing over through [urls] (base + backups).
     * Throws [DownloadCancelledException] promptly once [cancel] fires, even mid-read on a stalled socket.
     */
    @Throws(IOException::class)
    fun downloadStream(
        urls: List<String>,
        dest: File,
        cancel: DownloadCancelHandle,
        onProgress: (percent: Int) -> Unit,
    ) {
        if (urls.isEmpty()) throw IOException("缺少流下载地址")
        var lastError: IOException? = null
        for (url in urls) {
            if (cancel.isCancelled()) {
                dest.delete()
                throw DownloadCancelledException()
            }
            try {
                downloadSingleUrl(url, dest, cancel, onProgress)
                return
            } catch (e: IOException) {
                dest.delete()
                // A cancel-triggered disconnect surfaces as a plain SocketException; report it as a cancel.
                if (e is DownloadCancelledException || cancel.isCancelled()) throw DownloadCancelledException()
                lastError = e
            }
        }
        throw lastError ?: IOException("流下载失败")
    }

    private fun downloadSingleUrl(
        urlStr: String,
        dest: File,
        cancel: DownloadCancelHandle,
        onProgress: (percent: Int) -> Unit,
    ) {
        val conn = URL(urlStr).openConnection() as? HttpURLConnection ?: throw IOException("非 HTTP 下载地址")
        var completed = false
        cancel.track(conn).use {
            try {
                conn.requestMethod = "GET"
                conn.connectTimeout = STREAM_CONNECT_TIMEOUT_MS
                conn.readTimeout = STREAM_READ_TIMEOUT_MS
                conn.setRequestProperty("Accept-Encoding", "identity")
                conn.setRequestProperty("Referer", REFERER)
                conn.setRequestProperty("User-Agent", USER_AGENT)
                val code = conn.responseCode
                if (code !in 200..299) throw IOException("HTTP $code")
                val total = conn.contentLengthLong
                dest.parentFile?.mkdirs()
                val progress = Progress(total, onProgress)
                conn.inputStream.use { input ->
                    FileOutputStream(dest).use { output ->
                        val chunk = ByteArray(STREAM_BUFFER_BYTES)
                        var size = input.read(chunk)
                        while (size >= 0) {
                            output.write(chunk, 0, size)
                            progress.add(size)
                            if (cancel.isCancelled()) throw DownloadCancelledException()
                            size = input.read(chunk)
                        }
                    }
                }
                val readTotal = progress.done
                if (total > 0L && readTotal != total) throw IOException("下载不完整 ($readTotal/$total)")
                if (dest.length() <= 0L) throw IOException("下载文件为空")
                completed = true
            } finally {
                if (!completed) conn.disconnect()
            }
        }
    }

    /** GETs [baseUrl] with [params] signed. When the site refuses the signature, tries once more with a key it just handed out. */
    private fun getWbiSigned(baseUrl: String, params: Map<String, String>, cookies: String): HttpBytesResult {
        fun ask(held: HeldKey?): HttpBytesResult {
            val key = held?.key ?: newWbiKey(cookies).getOrElse { return HttpBytesResult.Failure("没有拿到签名密钥，${it.message}") }
            return getBytes("$baseUrl?${key.sign(params, System.currentTimeMillis() / 1000)}", cookies, MAX_JSON_BYTES)
        }
        val first = ask(wbiKey?.takeIf { System.nanoTime() - it.sinceNs < WBI_KEEP_NS })
        if (first !is HttpBytesResult.Ok || !WbiKey.isRefusal(first.text())) return first
        wbiKey = null
        return ask(null) as? HttpBytesResult.Ok ?: first
    }

    private fun newWbiKey(cookies: String): Result<WbiKey> = when (val nav = getBytes(NAV_URL, cookies, MAX_JSON_BYTES)) {
        is HttpBytesResult.Failure -> Result.failure(IOException(nav.reason))
        is HttpBytesResult.Ok -> when (val key = WbiKey.fromNav(nav.text())) {
            null -> Result.failure(IOException("B 站的回复里没有它"))
            else -> Result.success(key).also { wbiKey = HeldKey(key, System.nanoTime()) }
        }
    }

    private fun getBytes(url: String, cookies: String, maxBytes: Int, timeoutMs: Int = API_TIMEOUT_MS): HttpBytesResult {
        try {
            val conn = URL(url).openConnection() as? HttpURLConnection
                ?: return HttpBytesResult.Failure("非 HTTP 地址")
            var completed = false
            try {
                conn.requestMethod = "GET"
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs
                conn.setRequestProperty("Referer", REFERER)
                conn.setRequestProperty("User-Agent", USER_AGENT)
                if (cookies.isNotBlank()) {
                    // A redirect would resend the login cookie to whatever host it points at.
                    conn.instanceFollowRedirects = false
                    conn.setRequestProperty("Cookie", cookies)
                }
                val code = conn.responseCode
                if (code !in 200..299) return HttpBytesResult.Failure("HTTP $code", code)
                if (conn.contentLengthLong > maxBytes) return HttpBytesResult.Failure("响应超过 $maxBytes 字节")
                val bytes = conn.inputStream.use { readLimited(it, maxBytes) }
                completed = true
                return HttpBytesResult.Ok(bytes)
            } finally {
                if (!completed) conn.disconnect()
            }
        } catch (_: SocketTimeoutException) {
            return HttpBytesResult.Failure("请求超时")
        } catch (e: IOException) {
            return HttpBytesResult.Failure("网络错误：${e.message ?: e.javaClass.simpleName}")
        } catch (e: Exception) {
            return HttpBytesResult.Failure("请求异常：${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun readLimited(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (out.size() + n > limit) throw IOException("响应超过 $limit 字节")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
