package io.github.bilienhancer.net

import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class BiliWebHttpTest {
    private val dest = File.createTempFile("stream", ".m4s")
    private val percents = ArrayList<Int>()

    @After
    fun cleanUp() {
        dest.delete()
    }

    /** The address of a server that answers one request with [body], and claims that it is [length] bytes long. */
    private fun serving(body: String, length: Int? = body.length): String {
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            server.use {
                it.accept().use { client ->
                    val request = client.getInputStream().bufferedReader()
                    while (!request.readLine().isNullOrEmpty()) { }
                    val size = length?.let { "Content-Length: $it\r\n" }.orEmpty()
                    client.getOutputStream().write("HTTP/1.1 200 OK\r\nConnection: close\r\n$size\r\n$body".toByteArray())
                }
            }
        }
        return "http://${server.inetAddress.hostAddress}:${server.localPort}"
    }

    private fun download(vararg urls: String, cancel: DownloadCancelHandle = DownloadCancelHandle()) =
        BiliWebHttp.downloadStream(urls.toList(), dest, cancel) { percents += it }

    @Test
    fun aStreamThatBreaksOffIsTakenFromTheBackup() {
        download(serving("half", length = 50), serving("whole"))
        assertEquals("whole", dest.readText())
        assertEquals(100, percents.last())
    }

    @Test
    fun halfAStreamIsNotKept() {
        assertThrows(IOException::class.java) { download(serving("half", length = 50)) }
        assertFalse(dest.exists())
    }

    @Test
    fun aStreamOfUnknownLengthHasNoPercentage() {
        download(serving("whole", length = null))
        assertEquals("whole", dest.readText())
        assertEquals(listOf(-1), percents.distinct())
    }

    @Test
    fun aCancelledDownloadStopsAndLeavesNothing() {
        val cancel = DownloadCancelHandle()
        cancel.cancel()
        assertThrows(DownloadCancelledException::class.java) { download(serving("whole"), cancel = cancel) }
        assertFalse(dest.exists())
    }
}
