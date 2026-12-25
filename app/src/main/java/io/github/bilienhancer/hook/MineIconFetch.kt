package io.github.bilienhancer.hook

import io.github.bilienhancer.core.MineIcons
import io.github.bilienhancer.net.BiliWebHttp
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** One GET of a Mine-page icon, bytes untouched. Blocks, so never call it on the main thread. */
internal object MineIconFetch {
    private const val TIMEOUT_MS = 5_000

    /** The image bytes of an http or https [url]. Null for a failed request or a body over [MineIcons.MAX_BYTES]. */
    fun get(url: String): ByteArray? {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", BiliWebHttp.USER_AGENT)
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            if (connection.contentLength > MineIcons.MAX_BYTES) return null
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            connection.inputStream.use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > MineIcons.MAX_BYTES) return null
                }
            }
            return out.toByteArray()
        } finally {
            connection.disconnect()
        }
    }
}
