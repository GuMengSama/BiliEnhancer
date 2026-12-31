package io.github.bilienhancer.net

import com.sun.net.httpserver.HttpServer
import io.github.bilienhancer.core.Apk
import io.github.bilienhancer.core.NoteBlock
import io.github.bilienhancer.core.NoteSpan
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ReleaseHttpTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val url = "http://127.0.0.1:${server.address.port}/"
    private var userAgent: String? = null

    @After
    fun stop() = server.stop(0)

    private fun answer(status: Int, body: String) {
        server.createContext("/") {
            userAgent = it.requestHeaders.getFirst("User-Agent")
            val bytes = body.toByteArray()
            it.sendResponseHeaders(status, bytes.size.toLong())
            it.responseBody.use { out -> out.write(bytes) }
        }
        server.start()
    }

    private fun failure() = assertThrows(IOException::class.java) { ReleaseHttp.latest(url) }.message

    @Test
    fun theLatestReleaseIsReadWithoutNamingTheDevice() {
        answer(200, """{"tag_name":"v1.2.0","html_url":"https://example.com/page","body":"说明","assets":[]}""")
        val release = ReleaseHttp.latest(url)
        assertEquals("1.2.0", release.version)
        assertEquals(listOf(NoteBlock.Paragraph(listOf(NoteSpan("说明")))), release.notes)
        assertEquals("BiliEnhancer", userAgent)
    }

    private fun download(size: Long, sha256: String?): String {
        val out = ByteArrayOutputStream()
        runBlocking { ReleaseHttp.download(Apk(url, size, sha256), out) {} }
        return out.toString("UTF-8")
    }

    private fun refusal(size: Long, sha256: String?) = assertThrows(IOException::class.java) { download(size, sha256) }.message

    @Test
    fun onlyTheListedFileIsAccepted() {
        answer(200, "hello")
        assertEquals("hello", download(5, HELLO_SHA256))
        assertEquals("hello", download(5, null))
        assertEquals("安装包校验失败", refusal(5, HELLO_SHA256.reversed()))
        assertEquals("安装包校验失败", refusal(6, null))
        assertEquals("安装包校验失败", refusal(4, null))
    }

    @Test
    fun aRateLimitSaysToWait() {
        answer(403, "{}")
        assertEquals("GitHub 限制了请求次数，请稍后再试", failure())
    }

    @Test
    fun anotherStatusIsNamed() {
        answer(500, "")
        assertEquals("HTTP 500", failure())
    }

    @Test
    fun aPageThatIsNotTheApiIsNotARelease() {
        answer(200, "<html></html>")
        assertEquals("无法识别返回内容", failure())
    }

    @Test
    fun aServerThatIsGoneIsAFailedConnection() {
        server.start()
        server.stop(0)
        assertEquals("连接失败", failure())
    }

    private companion object {
        const val HELLO_SHA256 = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
    }
}
