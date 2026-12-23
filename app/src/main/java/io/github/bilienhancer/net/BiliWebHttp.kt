package io.github.bilienhancer.net

import io.github.bilienhancer.core.AiSummaryOutcome
import io.github.bilienhancer.core.CapturedVideoMeta
import io.github.bilienhancer.core.DownloadOption
import io.github.bilienhancer.core.VideoToolsCodec
import io.github.bilienhancer.core.WbiSigner
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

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
    private const val WBI_TTL_MS = 60 * 60 * 1000L

    @Volatile private var cachedMixinKey: String? = null
    @Volatile private var cachedMixinAtMs: Long = 0L

    /** A bounded GET's outcome: the body, or why there is none (HTTP status, timeout, I/O error). */
    private sealed interface HttpBytesResult {
        class Ok(val bytes: ByteArray) : HttpBytesResult {
            fun text(): String = bytes.toString(Charsets.UTF_8)
        }

        class Failure(val reason: String) : HttpBytesResult
    }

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

    /** Fetches official AI video summary and outline via WBI-signed `/x/web-interface/view/conclusion/get`. */
    fun fetchAiSummary(bvid: String, cid: Long, upMid: Long, cookies: String): AiSummaryOutcome {
        if (cookies.isBlank()) {
            return AiSummaryOutcome.Error("未检测到登录 Cookie，请先登录 B 站账号")
        }
        val params = mapOf(
            "bvid" to bvid,
            "cid" to cid.toString(),
            "up_mid" to upMid.toString(),
        )
        return when (val res = getWbiSigned(CONCLUSION_URL, params, cookies)) {
            is HttpBytesResult.Ok -> VideoToolsCodec.parseAiSummary(res.text())
            is HttpBytesResult.Failure -> AiSummaryOutcome.Error("请求 AI 总结接口失败：${res.reason}")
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
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long) -> Unit,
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
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long) -> Unit,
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
                var readTotal = 0L
                conn.inputStream.buffered(STREAM_BUFFER_BYTES).use { input ->
                    FileOutputStream(dest).buffered(STREAM_BUFFER_BYTES).use { output ->
                        val buffer = ByteArray(STREAM_BUFFER_BYTES)
                        var reportedBytes = -1L
                        var lastPercent = -1
                        var lastReportNs = 0L
                        while (true) {
                            if (cancel.isCancelled()) throw DownloadCancelledException()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            readTotal += n
                            val pct = if (total > 0L) ((readTotal * 100L) / total).toInt().coerceIn(0, 100) else -1
                            val now = System.nanoTime()
                            val first = reportedBytes < 0L
                            val finished = total > 0L && readTotal >= total
                            val due = now - lastReportNs >= PROGRESS_INTERVAL_NS && (total <= 0L || pct != lastPercent)
                            if (first || finished || due) {
                                lastPercent = pct
                                lastReportNs = now
                                reportedBytes = readTotal
                                onProgress(pct, readTotal, total)
                            }
                        }
                        output.flush()
                        if (total <= 0L && reportedBytes != readTotal) onProgress(-1, readTotal, total)
                    }
                }
                if (total > 0L && readTotal != total) throw IOException("下载不完整 ($readTotal/$total)")
                if (dest.length() <= 0L) throw IOException("下载文件为空")
                completed = true
            } finally {
                if (!completed) conn.disconnect()
            }
        }
    }

    /** GETs [baseUrl] with WBI-signed [params]; on a `-403` / `-352` reply, refreshes the mixin key and retries once. */
    private fun getWbiSigned(baseUrl: String, params: Map<String, String>, cookies: String): HttpBytesResult {
        val first = requestSigned(baseUrl, params, cookies, resolveMixinKey(cookies))
        if (first !is HttpBytesResult.Ok || !WbiSigner.isSignatureRejected(first.text())) return first
        invalidateMixinKey()
        val retry = requestSigned(baseUrl, params, cookies, resolveMixinKey(cookies))
        return if (retry is HttpBytesResult.Ok) retry else first
    }

    private fun requestSigned(
        baseUrl: String,
        params: Map<String, String>,
        cookies: String,
        mixin: Result<String>,
    ): HttpBytesResult {
        val key = mixin.getOrElse { return HttpBytesResult.Failure("获取 WBI 签名密钥失败：${it.message}") }
        val query = WbiSigner.signQuery(params, key, System.currentTimeMillis() / 1000L)
        return getBytes("$baseUrl?$query", cookies, MAX_JSON_BYTES)
    }

    private fun resolveMixinKey(cookies: String): Result<String> {
        val now = System.currentTimeMillis()
        cachedMixinKey?.let { key ->
            if (now - cachedMixinAtMs < WBI_TTL_MS) return Result.success(key)
        }
        val nav = when (val res = getBytes(NAV_URL, cookies, MAX_JSON_BYTES)) {
            is HttpBytesResult.Ok -> res.text()
            is HttpBytesResult.Failure -> return Result.failure(IOException(res.reason))
        }
        val key = WbiSigner.parseMixinKeyFromNav(nav) ?: return Result.failure(IOException("nav 响应缺少 wbi_img"))
        cachedMixinKey = key
        cachedMixinAtMs = now
        return Result.success(key)
    }

    private fun invalidateMixinKey() {
        cachedMixinKey = null
        cachedMixinAtMs = 0L
    }

    private fun getBytes(url: String, cookies: String, maxBytes: Int): HttpBytesResult {
        try {
            val conn = URL(url).openConnection() as? HttpURLConnection
                ?: return HttpBytesResult.Failure("非 HTTP 地址")
            var completed = false
            try {
                conn.requestMethod = "GET"
                conn.connectTimeout = API_TIMEOUT_MS
                conn.readTimeout = API_TIMEOUT_MS
                conn.setRequestProperty("Referer", REFERER)
                conn.setRequestProperty("User-Agent", USER_AGENT)
                if (cookies.isNotBlank()) {
                    // A redirect would resend the login cookie to whatever host it points at.
                    conn.instanceFollowRedirects = false
                    conn.setRequestProperty("Cookie", cookies)
                }
                val code = conn.responseCode
                if (code !in 200..299) return HttpBytesResult.Failure("HTTP $code")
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
