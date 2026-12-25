package io.github.bilienhancer.hook

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.bilienhancer.core.Bvid
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.SponsorApi
import io.github.bilienhancer.core.VideoPage
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class SponsorFetchTest {
    private val handlers = Executors.newCachedThreadPool()
    private val servers = ArrayList<HttpServer>()
    private val page = VideoPage(170001L, 123456L)
    private val bvid = Bvid.of(page.aid)

    @After
    fun stop() {
        servers.forEach { it.stop(0) }
        handlers.shutdownNow()
    }

    private fun serve(handle: HttpExchange.() -> Unit): String {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = handlers
            createContext("/") {
                it.handle()
                it.close()
            }
            start()
        }
        servers += server
        return "http://127.0.0.1:${server.address.port}"
    }

    private fun HttpExchange.reply(code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        sendResponseHeaders(code, bytes.size.toLong())
        responseBody.write(bytes)
    }

    @Test
    fun segmentReadsSendTheFixedUserAgent() {
        val userAgents = CopyOnWriteArrayList<String?>()
        val paths = CopyOnWriteArrayList<String>()
        val url = serve {
            userAgents += requestHeaders.getFirst("User-Agent")
            paths += requestURI.path
            reply(404, "")
        }
        val fetcher = SponsorFetcher(servers = listOf(url))
        assertEquals("[]", fetcher.get(bvid, page, RecordingLogger()))
        assertEquals(listOf(SponsorApi.DEFAULT_USER_AGENT), userAgents)
        assertEquals(listOf("/api/skipSegments/f0f6"), paths)
    }
}
