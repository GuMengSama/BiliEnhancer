package io.github.bilienhancer.net

import io.github.bilienhancer.core.HttpReply
import io.github.bilienhancer.core.PreSendIOException
import io.github.bilienhancer.core.SponsorApi
import io.github.bilienhancer.core.SponsorTransport
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

/**
 * The [SponsorApi] over [HttpURLConnection] that `hook/` and `app/` share. It is not in `core/`, which has no blocking
 * network I/O.
 */
object SponsorHttp {
    /** Tests replace this so that they never reach the real server. */
    @Volatile
    internal var api = SponsorApi(transport = DefaultSponsorTransport)
}

private object DefaultSponsorTransport : SponsorTransport {
    private const val MAX_BYTES = 1 shl 20

    override fun execute(method: String, url: String, jsonBody: String?, userAgent: String, timeoutMs: Int): HttpReply {
        val conn = URL(url).openConnection() as HttpURLConnection
        var completed = false
        try {
            conn.requestMethod = method
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Origin", "BiliEnhancer")
            conn.setRequestProperty("User-Agent", userAgent)
            if (method == "POST") {
                // A 3xx must not be followed: the next hop would receive the private userID.
                conn.instanceFollowRedirects = false
                conn.doOutput = true
                if (jsonBody != null) {
                    val bytes = jsonBody.toByteArray(Charsets.UTF_8)
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    conn.setFixedLengthStreamingMode(bytes.size)
                    connectBeforeSend(conn)
                    conn.outputStream.use { it.write(bytes) }
                } else {
                    conn.setFixedLengthStreamingMode(0)
                    connectBeforeSend(conn)
                    conn.outputStream.close()
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.use(::readAll).orEmpty()
            completed = true
            return HttpReply(code, body)
        } finally {
            // Preserve HTTP keep-alive on clean stream completion; only force disconnect on errors.
            if (!completed) conn.disconnect()
        }
    }

    /**
     * Opens the socket only. Failures here happen before headers or body are written, so they are safe to fail over.
     * Anything thrown while writing the body stays a raw [IOException]: the server may already have seen the write.
     */
    private fun connectBeforeSend(conn: HttpURLConnection) {
        try {
            conn.connect()
        } catch (e: ConnectException) {
            throw PreSendIOException(e)
        } catch (e: UnknownHostException) {
            throw PreSendIOException(e)
        } catch (e: NoRouteToHostException) {
            throw PreSendIOException(e)
        } catch (e: SSLHandshakeException) {
            throw PreSendIOException(e)
        }
    }

    private fun readAll(input: InputStream): String {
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
