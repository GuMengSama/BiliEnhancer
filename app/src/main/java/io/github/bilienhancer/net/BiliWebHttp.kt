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
import java.net.URL

/** Thrown when a user cancels an active media download. */
class DownloadCancelledException : IOException("已取消下载")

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
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val API_TIMEOUT_MS = 12_000
    private const val STREAM_CONNECT_TIMEOUT_MS = 15_000
    private const val STREAM_READ_TIMEOUT_MS = 30_000
    private const val MAX_JSON_BYTES = 2 * 1024 * 1024
    private const val MAX_COVER_BYTES = 16 * 1024 * 1024
    private const val WBI_TTL_MS = 60 * 60 * 1000L

    @Volatile private var cachedMixinKey: String? = null
    @Volatile private var cachedMixinAtMs: Long = 0L

    fun fetchViewMeta(bvid: String, cookies: String): CapturedVideoMeta? {
        val body = getText("$VIEW_URL$bvid", cookies) ?: return null
        return VideoToolsCodec.parseWebViewMeta(body)
    }

    /**
     * Fetches DASH download tiers up to 8K (`qn=127`, `fnval=4048`, `fourk=1`).
     * Uses WBI-signed `/x/player/wbi/playurl` first and falls back to `/x/player/playurl` if WBI fails.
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
        val mixin = resolveMixinKey(cookies)
        if (mixin != null) {
            val signed = WbiSigner.signQuery(params, mixin, System.currentTimeMillis() / 1000L)
            val body = getText("$WBI_PLAYURL_URL?$signed", cookies)
            if (body != null) {
                val parsed = VideoToolsCodec.parsePlayUrlOptions(body)
                if (parsed.isSuccess) return parsed
            }
        }
        val legacyUrl = "$LEGACY_PLAYURL_URL?bvid=$bvid&cid=$cid&platform=web&qn=${VideoToolsCodec.MAX_QN}" +
            "&fnver=0&fnval=${VideoToolsCodec.MAX_FNVAL}&fourk=1"
        val legacyBody = getText(legacyUrl, cookies)
            ?: return Result.failure(IOException("无法连接 B 站播放流接口"))
        return VideoToolsCodec.parsePlayUrlOptions(legacyBody)
    }

    /** Fetches official AI video summary and outline via WBI-signed `/x/web-interface/view/conclusion/get`. */
    fun fetchAiSummary(bvid: String, cid: Long, upMid: Long, cookies: String): AiSummaryOutcome {
        if (cookies.isBlank()) {
            return AiSummaryOutcome.Error("未检测到登录 Cookie，请先登录 B 站账号")
        }
        return runCatching {
            val mixin = resolveMixinKey(cookies)
                ?: return AiSummaryOutcome.Error("获取 WBI 签名密钥失败")
            val outcome = requestConclusion(bvid, cid, upMid, mixin, cookies)
            if (outcome is AiSummaryOutcome.Error && outcome.message.contains("-403")) {
                invalidateMixinKey()
                val refreshed = resolveMixinKey(cookies)
                if (refreshed != null && refreshed != mixin) {
                    return requestConclusion(bvid, cid, upMid, refreshed, cookies)
                }
            }
            outcome
        }.getOrElse { t ->
            AiSummaryOutcome.Error("获取 AI 总结异常：${t.message ?: t.javaClass.simpleName}")
        }
    }

    private fun requestConclusion(
        bvid: String,
        cid: Long,
        upMid: Long,
        mixinKey: String,
        cookies: String,
    ): AiSummaryOutcome {
        val query = WbiSigner.signQuery(
            params = mapOf(
                "bvid" to bvid,
                "cid" to cid.toString(),
                "up_mid" to upMid.toString(),
            ),
            mixinKey = mixinKey,
            wtsSec = System.currentTimeMillis() / 1000L,
        )
        val body = getText("$CONCLUSION_URL?$query", cookies)
            ?: return AiSummaryOutcome.Error("请求 AI 总结接口失败")
        return VideoToolsCodec.parseAiSummary(body)
    }

    fun downloadCover(url: String): ByteArray? =
        getBytes(url, cookies = "", maxBytes = MAX_COVER_BYTES)

    /**
     * Downloads a DASH media stream into [dest], failing over through [urls] (base + backups).
     * Throws [DownloadCancelledException] promptly if [cancelled] becomes true.
     */
    @Throws(IOException::class)
    fun downloadStream(
        urls: List<String>,
        dest: File,
        cancelled: () -> Boolean,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long) -> Unit,
    ) {
        if (urls.isEmpty()) throw IOException("缺少流下载地址")
        var lastError: IOException? = null
        for (url in urls) {
            if (cancelled()) throw DownloadCancelledException()
            try {
                downloadSingleUrl(url, dest, cancelled, onProgress)
                return
            } catch (e: DownloadCancelledException) {
                dest.delete()
                throw e
            } catch (e: IOException) {
                dest.delete()
                lastError = e
            }
        }
        throw lastError ?: IOException("流下载失败")
    }

    private fun downloadSingleUrl(
        urlStr: String,
        dest: File,
        cancelled: () -> Boolean,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long) -> Unit,
    ) {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        var completed = false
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
            conn.inputStream.buffered(128 * 1024).use { input ->
                FileOutputStream(dest).buffered(128 * 1024).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    var readTotal = 0L
                    var lastPercent = -1
                    while (true) {
                        if (cancelled()) throw DownloadCancelledException()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        readTotal += n
                        val pct = if (total > 0L) ((readTotal * 100L) / total).toInt().coerceIn(0, 100) else -1
                        if (pct != lastPercent || total <= 0L) {
                            lastPercent = pct
                            onProgress(pct, readTotal, total)
                        }
                    }
                    output.flush()
                }
            }
            if (dest.length() <= 0L) throw IOException("下载文件为空")
            completed = true
        } finally {
            if (!completed) conn.disconnect()
        }
    }

    private fun resolveMixinKey(cookies: String): String? {
        val now = System.currentTimeMillis()
        cachedMixinKey?.let { key ->
            if (now - cachedMixinAtMs < WBI_TTL_MS) return key
        }
        val body = getText(NAV_URL, cookies) ?: return null
        val key = WbiSigner.parseMixinKeyFromNav(body) ?: return null
        cachedMixinKey = key
        cachedMixinAtMs = now
        return key
    }

    private fun invalidateMixinKey() {
        cachedMixinKey = null
        cachedMixinAtMs = 0L
    }

    private fun getText(url: String, cookies: String): String? =
        getBytes(url, cookies, MAX_JSON_BYTES)?.toString(Charsets.UTF_8)

    private fun getBytes(url: String, cookies: String, maxBytes: Int): ByteArray? = runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        var completed = false
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = API_TIMEOUT_MS
            conn.readTimeout = API_TIMEOUT_MS
            conn.setRequestProperty("Referer", REFERER)
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (cookies.isNotBlank()) conn.setRequestProperty("Cookie", cookies)
            val code = conn.responseCode
            if (code !in 200..299) return@runCatching null
            if (conn.contentLength > maxBytes) return@runCatching null
            val bytes = conn.inputStream.use { readLimited(it, maxBytes) }
            completed = true
            bytes
        } finally {
            if (!completed) conn.disconnect()
        }
    }.getOrNull()

    private fun readLimited(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (out.size() + n > limit) throw IOException("response exceeds $limit bytes")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
