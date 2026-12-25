package io.github.bilienhancer.hook

import com.sun.net.httpserver.HttpServer
import io.github.bilienhancer.net.BiliWebHttp
import java.net.InetSocketAddress
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class MineIconFetchTest {
    @Test
    fun anIconIsAskedForWithTheUserAgentOfTheOtherRequests() {
        var userAgent: String? = null
        val icon = byteArrayOf(1, 2, 3)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") {
                userAgent = it.requestHeaders.getFirst("User-Agent")
                it.sendResponseHeaders(200, icon.size.toLong())
                it.responseBody.write(icon)
                it.close()
            }
            start()
        }
        try {
            assertArrayEquals(icon, MineIconFetch.get("http://127.0.0.1:${server.address.port}/icon.png"))
        } finally {
            server.stop(0)
        }
        assertEquals(BiliWebHttp.USER_AGENT, userAgent)
    }
}
