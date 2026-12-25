package io.github.bilienhancer.net

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.bilienhancer.core.Region
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ServerCheckTest {
    @get:Rule val folder = TemporaryFolder()

    private val handlers = Executors.newCachedThreadPool()
    private val servers = ArrayList<HttpServer>()
    private val release = CountDownLatch(1)
    private val requests = CopyOnWriteArrayList<HttpExchange>()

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
                requests += it
                it.handle()
                it.close()
            }
            start()
        }
        servers += server
        return "http://127.0.0.1:${server.address.port}"
    }

    private fun answering(status: Int) = serve { sendResponseHeaders(status, -1) }

    private fun lines(servers: Map<Region, String>, limitMs: Long = 20_000) =
        ServerCheck.run(servers, limitMs).replace(Regex("\\d+ 毫秒"), "N 毫秒").lines()

    @Test
    fun anyHttpAnswerIsReachableAndARedirectIsNotFollowed() {
        val target = serve { sendResponseHeaders(200, -1) }
        val redirect = serve {
            responseHeaders.add("Location", "$target/elsewhere")
            sendResponseHeaders(302, -1)
        }

        assertEquals(
            listOf("香港/澳门：可访问，N 毫秒", "台湾：可访问，N 毫秒", "中国大陆：可访问，N 毫秒（服务器出错，HTTP 502）"),
            lines(mapOf(Region.HK to answering(404), Region.TW to redirect, Region.CN to answering(502))),
        )
        assertTrue(requests.none { it.requestURI.path == "/elsewhere" })
    }

    @Test
    fun theRequestIsABareGetOfTheRootSentOncePerAddress() {
        val server = answering(200)

        assertEquals(listOf("香港/澳门：可访问，N 毫秒", "台湾：可访问，N 毫秒"), lines(mapOf(Region.HK to server, Region.TW to server)))

        val request = requests.single()
        assertEquals("GET", request.requestMethod)
        assertEquals("/", request.requestURI.toString())
        assertEquals("BiliEnhancer", request.requestHeaders.getFirst("User-Agent"))
        assertNull(request.requestHeaders.getFirst("Cookie"))
    }

    @Test
    fun aSilentServerIsGivenUpAtTheLimitWithoutHoldingBackTheOthers() {
        val silent = serve { release.await(20, TimeUnit.SECONDS) }
        // A reserved port. One that was free a moment ago may go to the next server.
        val closed = "http://127.0.0.1:1"

        val started = System.nanoTime()
        val lines = lines(mapOf(Region.HK to silent, Region.TW to closed, Region.TH to "https://nowhere.invalid", Region.CN to answering(200)), limitMs = 3_000)

        assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started) < 10)
        assertEquals("香港/澳门：无法访问，请求超时", lines[0])
        assertEquals("台湾：无法访问，连接失败", lines[1])
        assertTrue(lines[2], lines[2].startsWith("东南亚：无法访问，"))
        assertEquals("中国大陆：可访问，N 毫秒", lines[3])
    }

    @Test
    fun withoutAServerItSaysSo() {
        assertEquals("未设置解析服务器", ServerCheck.run(emptyMap()))
    }

    @Test
    fun aSelfSignedServerIsNotReachableEvenAfterTheHostTrustsEverything() = withSelfSignedServer(folder.root) { url, _ ->
        assertEquals(listOf("香港/澳门：无法访问，TLS 握手失败"), lines(mapOf(Region.HK to url)))
    }
}
