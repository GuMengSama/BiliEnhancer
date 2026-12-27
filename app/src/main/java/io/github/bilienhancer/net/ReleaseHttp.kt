package io.github.bilienhancer.net

import io.github.bilienhancer.core.Apk
import io.github.bilienhancer.core.Release
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import javax.net.ssl.SSLException
import org.json.JSONException

/** Asks GitHub for the module's latest release and downloads it. Everything here blocks and throws an [IOException] whose message is for the person. */
object ReleaseHttp {
    private const val LATEST = "https://api.github.com/repos/GuMengSama/BiliEnhancer/releases/latest"
    private const val TIMEOUT_MS = 10_000

    fun latest(url: String = LATEST): Release = get(url, "application/vnd.github+json") { connection ->
        try {
            Release.parse(connection.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8))
        } catch (e: JSONException) {
            throw Refused("无法识别返回内容", e)
        }
    }

    /** Copies [apk] to [out], calling [onBytes] with the count so far, and refuses one that is not the file GitHub lists. */
    suspend fun download(apk: Apk, out: OutputStream, onBytes: suspend (Long) -> Unit) = get(apk.url, "application/octet-stream") { connection ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        connection.inputStream.use { input ->
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > apk.size) break
                digest.update(buffer, 0, count)
                out.write(buffer, 0, count)
                onBytes(total)
            }
        }
        val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
        if (total != apk.size || apk.sha256 != null && !apk.sha256.equals(sha256, ignoreCase = true)) throw Refused("安装包校验失败")
    }

    private inline fun <T> get(url: String, accept: String, read: (HttpURLConnection) -> T): T {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Accept", accept)
            // The system's own names the device model.
            connection.setRequestProperty("User-Agent", "BiliEnhancer")
            when (val status = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> Unit
                HttpURLConnection.HTTP_FORBIDDEN, 429 -> throw Refused("GitHub 限制了请求次数，请稍后再试")
                else -> throw Refused("HTTP $status")
            }
            return read(connection)
        } catch (e: Refused) {
            throw e
        } catch (e: IOException) {
            val reason = when (e) {
                is SocketTimeoutException -> "请求超时"
                is UnknownHostException -> "无法解析域名"
                is SSLException -> "TLS 握手失败"
                else -> "连接失败"
            }
            throw IOException(reason, e)
        } finally {
            connection.disconnect()
        }
    }

    private class Refused(message: String, cause: Throwable? = null) : IOException(message, cause)
}
