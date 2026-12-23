package io.github.bilienhancer.net

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.bilienhancer.core.CdnReport
import io.github.bilienhancer.core.ChoiceOption
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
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

    private fun run(api: String, nodes: List<ChoiceOption>, limitMs: Int = 3_000, stopped: () -> Boolean = { false }): List<CdnReport> =
        ArrayList<CdnReport>().also { reports -> CdnTest(api, limitMs).run(nodes, stopped) { reports += it } }

    private fun CdnReport.names() = speeds.map { it.node.label }

    @Test
    fun eachResultShowsAsItComesWithTheFastestFirst() {
        val slow = node("slow") {
            Thread.sleep(400)
            send(206, ByteArray(SAMPLE))
        }
        val down = node("down") { send(503, ByteArray(10)) }
        val fast = node("fast") { send(206, ByteArray(SAMPLE)) }

        val reports = run(api(playable), listOf(slow, down, fast))

        assertEquals(listOf("正在测速…", "正在测速…", "正在测速…", "测速完成，点节点选用"), reports.map { it.status })
        assertEquals(listOf("…", "…", "…"), reports[0].speeds.map { it.label })
        assertEquals(listOf("slow", "down", "fast"), reports[1].names())
        assertEquals(listOf("fast", "slow", "down"), reports[3].names())
        assertEquals("失败", reports[3].speeds.last().label)
        assertTrue(reports[3].speeds[1].kbps!! in 1_000..5_120)
    }

    @Test
    fun aNodeThatIsSlowOrSendsLittleIsRatedOnWhatArrived() {
        val trickle = node("trickle") {
            sendResponseHeaders(206, SAMPLE.toLong())
            try {
                while (true) {
                    responseBody.write(ByteArray(16 * 1024))
                    responseBody.flush()
                    Thread.sleep(50)
                }
            } catch (_: java.io.IOException) {
                // Hung up on.
            }
        }
        val silent = node("silent") { release.await(20, TimeUnit.SECONDS) }

        val started = System.nanoTime()
        val last = run(api(playable), listOf(silent, trickle), limitMs = 600).last()

        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 3_000)
        assertEquals(listOf("trickle", "silent"), last.names())
        assertTrue("${last.speeds}", last.speeds.first().kbps!! in 50..400)
        assertEquals(0, last.speeds.last().kbps)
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
        var stopped = false
        val first = node("first") {
            stopped = true
            send(206, ByteArray(SAMPLE))
        }
        val second = node("second") { send(206, ByteArray(SAMPLE)) }

        assertEquals(1, run(api(playable), listOf(first, second)) { stopped }.size)
        assertEquals(1, asked.count { it == FILE })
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
