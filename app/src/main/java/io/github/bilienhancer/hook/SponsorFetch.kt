package io.github.bilienhancer.hook

import io.github.bilienhancer.core.SponsorBlock
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** One GET of the BilibiliSponsorBlock reply for a hash prefix. Blocks, so never call it on the main thread. */
internal object SponsorFetch {
    private const val TIMEOUT_MS = 5_000
    private const val MAX_BYTES = 1 shl 20

    /** The reply text. A 404 means no video of that prefix has segments, which is the empty list. */
    fun get(bvid: String): String {
        val connection = URL(SponsorBlock.url(SponsorBlock.SERVERS.first(), bvid)).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/json")
            return when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> connection.inputStream.use { read(it) }
                HttpURLConnection.HTTP_NOT_FOUND -> "[]"
                else -> throw IOException("HTTP $code")
            }
        } finally {
            connection.disconnect()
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
