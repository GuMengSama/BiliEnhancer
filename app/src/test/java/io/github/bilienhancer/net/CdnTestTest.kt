package io.github.bilienhancer.net

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.bilienhancer.core.CdnReport
import io.github.bilienhancer.core.ChoiceOption
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.CacheRequest
import java.net.CacheResponse
import java.net.InetSocketAddress
import java.net.ResponseCache
import java.net.URI
import java.net.URLConnection
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val FILE = "/upgcxcode/1/2/3.m4s?upsig=1&mid=0"
private const val SAMPLE = 2 * 1024 * 1024

class CdnTestTest {
    @get:Rule val folder = TemporaryFolder()

    private val handlers = Executors.newCachedThreadPool()
    private val servers = ArrayList<HttpServer>()
    private val release = CountDownLatch(1)
    private val asked = CopyOnWriteArrayList<String>()
    private val headers = CopyOnWriteArrayList<Map<String, List<String>>>()

    @After
    fun stop() {
        release.countDown()
        servers.forEach { it.stop(0) }
        handlers.shutdownNow()
    }

    private fun serve(handle: HttpExchange.() -> Unit): String {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = handlers
            createContext("/") {
                asked += it.requestURI.toString()
                headers += it.requestHeaders.toMap()
                it.handle()
                it.close()
            }
            start()
        }
        servers += server
        return "127.0.0.1:${server.address.port}"
    }

    private fun HttpExchange.send(status: Int, body: ByteArray) {
        sendResponseHeaders(status, body.size.toLong())
        try {
            responseBody.write(body)
        } catch (_: java.io.IOException) {
            // The test reads no more than it needs.
        }
    }

    private fun node(name: String, handle: HttpExchange.() -> Unit) = ChoiceOption(serve(handle), name)

    private fun api(vararg replies: String): String {
        val count = AtomicInteger()
        return "http://" + serve { send(200, replies[count.getAndIncrement()].toByteArray()) }
    }

    private val playable = """{"code":0,"data":{"dash":{"video":[{"bandwidth":1,"base_url":"http://upos-sz-mirrorcos.bilivideo.com$FILE"}]}}}"""

    /** Moves only in [pass], so that how fast this machine is changes no speed and uses up no limit. */
    private val clock = AtomicLong()

    private fun pass(ms: Long) = clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(ms))

    private fun run(api: String, nodes: List<ChoiceOption>, limitMs: Int = 60_000, stopped: () -> Boolean = { false }): List<CdnReport> =
        ArrayList<CdnReport>().also { reports -> CdnTest(api, limitMs, clock::get).run(nodes, stopped) { reports += it } }

    /** What [test] gives when every node sends [body]. The client reads it with no socket in between. */
    private fun <T> withSample(body: InputStream, test: () -> T): T {
        val before = ResponseCache.getDefault()
        ResponseCache.setDefault(object : ResponseCache() {
            override fun put(uri: URI, connection: URLConnection): CacheRequest? = null
            override fun get(uri: URI, method: String, headers: Map<String, List<String>>): CacheResponse? =
                if (!uri.toString().endsWith(FILE)) null else object : CacheResponse() {
                    override fun getHeaders(): Map<String?, List<String>> = mapOf(null to listOf("HTTP/1.1 206 Partial Content"))
                    override fun getBody() = body
                }
        })
        return try {
            test()
        } finally {
            ResponseCache.setDefault(before)
        }
    }

    /** Far from what [test] takes, and from the 20 s for which a silent node holds a client that waits for it. */
    private fun <T> withoutWaiting(test: () -> T): T {
        val started = System.nanoTime()
        return test().also { assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started) < 10) }
    }

    private fun CdnReport.names() = speeds.map { it.node.label }

    @Test
    fun eachResultShowsAsItComesWithTheFastestFirst() {
        val slow = node("slow") {
            pass(400)
            send(206, ByteArray(SAMPLE))
        }
        val down = node("down") { send(503, ByteArray(10)) }
        val fast = node("fast") {
            pass(100)
            send(206, ByteArray(SAMPLE))
        }

        val reports = run(api(playable), listOf(slow, down, fast))

        assertEquals(listOf("正在测速…", "正在测速…", "正在测速…", "测速完成，点节点选用"), reports.map { it.status })
        assertEquals(listOf("…", "…", "…"), reports[0].speeds.map { it.label })
        assertEquals(listOf("slow", "down", "fast"), reports[1].names())
        assertEquals(listOf("fast", "slow", "down"), reports[3].names())
        assertEquals(listOf(20_480, 5_120, 0), reports[3].speeds.map { it.kbps })
        assertEquals("失败", reports[3].speeds.last().label)
    }

    @Test
    fun aNodeThatPassesTheRequestOnOrIgnoresTheRangeFails() {
        val elsewhere = AtomicInteger()
        val target = serve { elsewhere.incrementAndGet() }
        val moved = node("moved") {
            responseHeaders.add("Location", "http://$target/")
            sendResponseHeaders(302, -1)
        }
        val whole = node("whole") { send(200, ByteArray(100)) }

        val last = run(api(playable), listOf(moved, whole)).last()

        assertEquals(CdnReport("测速失败，所有节点都没有返回数据", last.speeds), last)
        assertEquals(listOf(0, 0), last.speeds.map { it.kbps })
        assertEquals(0, elsewhere.get())
    }

    @Test
    fun theSecondVideoIsUsedWhenTheFirstIsGoneAndWithoutAnyTheTestSaysSo() {
        val gone = """{"code":-404,"message":"啥都木有"}"""
        val good = node("good") { send(206, ByteArray(SAMPLE)) }

        assertEquals("测速完成，点节点选用", run(api(gone, playable), listOf(good)).last().status)
        assertEquals(CdnReport("测速失败，获取不到测试视频", emptyList()), run(api(gone, "<html>"), listOf(good)).last())
    }

    @Test
    fun aStoppedTestAsksNoOtherNodeAndShowsNothingMore() {
        val stopped = AtomicBoolean()
        val first = node("first") {
            stopped.set(true)
            send(206, ByteArray(SAMPLE))
        }
        val second = node("second") { send(206, ByteArray(SAMPLE)) }

        assertEquals(1, run(api(playable), listOf(first, second)) { stopped.get() }.size)
        assertEquals(1, asked.count { it == FILE })
    }

    @Test
    fun theLimitCoversAllStepsOfANodeTogether() {
        val silent = node("silent") {
            pass(60_000)
            release.await(20, TimeUnit.SECONDS)
        }
        val drip = node("drip") {
            pass(45_000)
            sendResponseHeaders(206, 2)
            pass(45_000)
            release.await(20, TimeUnit.SECONDS)
        }
        val next = node("next") {
            pass(100)
            send(206, ByteArray(SAMPLE))
        }

        val last = withoutWaiting { run(api(playable), listOf(silent, drip, next), limitMs = 60_000).last() }

        assertEquals(listOf("next", "silent", "drip"), last.names())
        assertEquals(listOf(20_480, 0, 0), last.speeds.map { it.kbps })
    }

    @Test
    fun aNodeThatStallsIsRatedOnWhatArrivedBefore() {
        val body = object : InputStream() {
            var chunks = 12
            override fun read() = error("one byte at a time")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (chunks-- > 0) return len.also { pass(50) }
                pass(400)
                release.await(20, TimeUnit.SECONDS)
                return -1
            }
        }

        val last = withoutWaiting { withSample(body) { run(api(playable), listOf(node("stalling") {}), limitMs = 1_000).last() } }

        assertEquals("测速完成，点节点选用", last.status)
        assertEquals("12 times 16 KB in a second", 192, last.speeds.single().kbps)
    }

    @Test
    fun aTestClosedWhileItLooksForAVideoAsksForNoOtherAndShowsNothingMore() {
        val stopped = AtomicBoolean()
        val api = "http://" + serve {
            stopped.set(true)
            send(200, """{"code":-404}""".toByteArray())
        }

        val reports = run(api, listOf(node("unused") { send(206, ByteArray(SAMPLE)) })) { stopped.get() }

        assertEquals(listOf("正在测速…"), reports.map { it.status })
        assertEquals(1, asked.size)
    }

    @Test
    fun closingEndsTheTestAtOnceWhateverItWaitsFor() {
        val stopped = AtomicBoolean()
        val silent: HttpExchange.() -> Unit = {
            stopped.set(true)
            release.await(20, TimeUnit.SECONDS)
        }
        val stalling: HttpExchange.() -> Unit = {
            sendResponseHeaders(if (requestURI.toString() == FILE) 206 else 200, SAMPLE.toLong())
            responseBody.write(ByteArray(1024))
            responseBody.flush()
            silent()
        }
        val tests = listOf(silent, stalling).flatMap { hang ->
            listOf("http://" + serve(hang) to emptyList(), api(playable) to listOf(node("hanging", hang)))
        }

        for ((api, nodes) in tests) {
            stopped.set(false)
            val reports = withoutWaiting { run(api, nodes) { stopped.get() } }

            assertEquals(listOf("正在测速…"), reports.map { it.status })
        }
    }

    @Test
    fun anEndlessVideoReplyIsGivenUpOn() {
        val sent = AtomicLong()
        val api = "http://" + serve {
            sendResponseHeaders(200, 0)
            try {
                while (sent.get() < 64L * SAMPLE) {
                    responseBody.write(ByteArray(64 * 1024))
                    sent.addAndGet(64 * 1024)
                }
            } catch (_: java.io.IOException) {
                // Hung up on.
            }
        }

        assertEquals("测速失败，获取不到测试视频", run(api, emptyList()).last().status)
        assertEquals(2, asked.size)
        assertTrue("$sent", sent.get() < 64L * SAMPLE)
    }

    @Test
    fun noMoreIsReadThanTheSampleWhenANodeSendsMore() {
        val read = AtomicInteger()
        // Its first read ends short, so that whole buffers after it do not add up to the sample.
        val body = object : ByteArrayInputStream(ByteArray(2 * SAMPLE)) {
            override fun read(b: ByteArray, off: Int, len: Int): Int =
                super.read(b, off, if (pos == 0) minOf(len, 1_000) else len).also { if (it > 0) read.addAndGet(it) }
        }

        assertEquals("测速完成，点节点选用", withSample(body) { run(api(playable), listOf(node("generous") {})) }.last().status)
        assertEquals(SAMPLE, read.get())
    }

    @Test
    fun theRequestsNameNoAccount() {
        run(api(playable), listOf(node("good") { send(206, ByteArray(SAMPLE)) }))

        assertEquals(listOf("/?avid=355749246&cid=1115447032&qn=64&fnval=16", FILE), asked)
        val known = setOf("user-agent", "referer", "accept-encoding", "accept", "host", "connection")
        assertEquals(listOf(known, known + "range"), headers.map { sent -> sent.keys.map { it.lowercase() }.toSet() })
        assertEquals(listOf("bytes=0-2097151"), headers[1]["Range"])
    }

    @Test
    fun aSelfSignedServerGivesNoSampleEvenAfterTheHostTrustsEverything() = withSelfSignedServer(folder.root) { url, requests ->
        assertEquals("测速失败，获取不到测试视频", run("$url/video", emptyList()).last().status)
        assertEquals(emptyList<String>(), requests)
    }
}
