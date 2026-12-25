package io.github.bilienhancer.net

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val SAMPLE = 256 * 1024

class CdnHttpTest {
    @get:Rule val folder = TemporaryFolder()

    private val handlers = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = handlers
        start()
    }
    private val address = "http://127.0.0.1:${server.address.port}"
    private val release = CountDownLatch(1)
    private val probe = CdnHttp()

    @After
    fun stop() {
        release.countDown()
        server.stop(0)
        handlers.shutdownNow()
    }

    private fun on(path: String, handle: HttpExchange.() -> Unit): String {
        server.createContext(path) { it.handle() }
        return address + path
    }

    private fun HttpExchange.send(status: Int, size: Int) {
        sendResponseHeaders(status, size.toLong())
        responseBody.use { it.write(ByteArray(size)) }
    }

    @Test
    fun theFirstToDeliverTheSampleWinsWithoutWaitingForTheOthers() {
        val stalled = on("/stalled") {
            sendResponseHeaders(206, SAMPLE.toLong())
            responseBody.write(ByteArray(1024))
            responseBody.flush()
            release.await(20, TimeUnit.SECONDS)
        }
        val good = on("/good") { send(206, SAMPLE) }

        val started = System.nanoTime()
        assertEquals(good, probe.fastest(listOf(stalled, good), SAMPLE, 15_000))
        assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started) < 10)
        assertNull(probe.fastest(listOf(stalled), SAMPLE, 300))
        assertNull(probe.fastest(listOf(good), SAMPLE, 0))
    }

    @Test
    fun onlyAPartialReplyCounts() {
        val target = CountDownLatch(1)
        val elsewhere = on("/elsewhere") {
            target.countDown()
            send(206, SAMPLE)
        }
        val moved = on("/moved") {
            responseHeaders.add("Location", elsewhere)
            sendResponseHeaders(302, -1)
            close()
        }
        val refused = on("/refused") { send(403, 100) }
        val whole = on("/whole") { send(200, SAMPLE) }

        assertNull(probe.fastest(listOf(moved, refused, whole, "not a url"), SAMPLE, 5_000))
        assertEquals("the redirect is not followed", 1L, target.count)
    }

    @Test
    fun noMoreThanTheSampleIsReadFromANodeThatSendsTheWholeFile() {
        val sent = AtomicLong()
        val ended = CountDownLatch(1)
        val file = 256L * 1024 * 1024
        val url = on("/file") {
            sendResponseHeaders(206, file)
            try {
                repeat((file / SAMPLE).toInt()) {
                    responseBody.write(ByteArray(SAMPLE))
                    sent.addAndGet(SAMPLE.toLong())
                }
            } catch (_: IOException) {
                // The probe hung up.
            } finally {
                ended.countDown()
            }
        }

        assertEquals(url, probe.fastest(listOf(url), SAMPLE, 15_000))
        assertTrue(ended.await(20, TimeUnit.SECONDS))
        assertTrue("only what the sockets buffer goes out beyond it: ${sent.get()}", sent.get() < file / 8)
    }

    @Test
    fun aSampleOfUnknownLengthCountsWhenItIsWhole() {
        fun chunked(path: String, size: Int) = on(path) {
            sendResponseHeaders(206, 0)
            responseBody.use { it.write(ByteArray(size)) }
        }
        val whole = chunked("/whole", SAMPLE)

        assertEquals(whole, probe.fastest(listOf(whole), SAMPLE, 15_000))
        assertNull(probe.fastest(listOf(chunked("/part", SAMPLE - 1)), SAMPLE, 5_000))
    }

    @Test
    fun theRequestAsksForTheSampleAndSaysNothingElse() {
        val headers = CopyOnWriteArrayList<Map<String, List<String>>>()
        val url = on("/file") {
            headers += requestHeaders.toMap()
            send(206, 1000)
        }

        assertEquals("a file shorter than the sample", "$url?upsig=1", probe.fastest(listOf("$url?upsig=1"), SAMPLE, 15_000))

        val sent = headers.single()
        assertEquals(listOf("bytes=0-262143"), sent["Range"])
        assertEquals(setOf("range", "user-agent", "accept-encoding", "accept", "host", "connection"), sent.keys.map { it.lowercase() }.toSet())
    }

    @Test
    fun aSelfSignedNodeNeverWinsEvenAfterTheHostTrustsEverything() = withSelfSignedServer(folder.root) { url, requests ->
        assertNull(probe.fastest(listOf("$url/video"), 2, 5_000))
        assertEquals(emptyList<String>(), requests)
    }
}
