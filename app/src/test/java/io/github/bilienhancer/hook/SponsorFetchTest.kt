package io.github.bilienhancer.hook

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.bilienhancer.core.BranchLog
import io.github.bilienhancer.core.Bvid
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.SponsorApi
import io.github.bilienhancer.core.SponsorBlock
import io.github.bilienhancer.core.Trail
import io.github.bilienhancer.core.VideoPage
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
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
        val fetcher = SponsorFetcher(servers = listOf(url), primary = url)
        assertEquals("[]", fetcher.get(bvid, page, RecordingLogger()))
        assertEquals(listOf(SponsorApi.DEFAULT_USER_AGENT), userAgents)
        assertEquals(listOf("/api/skipSegments/f0f6"), paths)
    }

    @Test
    fun afterSubmissionReadsGoToPrimaryEvenWhenAMirrorWasPreferredAndFaster() {
        val oldBody = """[{"videoID":"$bvid","segments":[{"cid":"${page.cid}","category":"sponsor","actionType":"skip","segment":[10,20],"UUID":"old"}]}]"""
        val newBody = """[{"videoID":"$bvid","segments":[{"cid":"${page.cid}","category":"sponsor","actionType":"skip","segment":[10,20],"UUID":"old"},{"cid":"${page.cid}","category":"intro","actionType":"skip","segment":[0,5],"UUID":"new"}]}]"""

        var now = 1_000L
        val primaryMode = AtomicInteger(0) // 0 = failing, 1 = slow fresh, 2 = failing again
        val primaryHits = AtomicInteger()
        val mirrorHits = AtomicInteger()

        val primaryUrl = serve {
            primaryHits.incrementAndGet()
            when (primaryMode.get()) {
                0, 2 -> reply(503, "down")
                1 -> {
                    Thread.sleep(100)
                    reply(200, newBody)
                }
            }
        }
        val mirrorUrl = serve {
            mirrorHits.incrementAndGet()
            reply(200, oldBody)
        }

        val fetcher = SponsorFetcher(
            servers = listOf(primaryUrl, mirrorUrl),
            primary = primaryUrl,
            clock = { now },
            hedgeMs = 25L,
        )

        // Initial read: primary fails (enters backoff), mirror wins and becomes preferred.
        val first = SponsorBlock.parseAll(fetcher.get(bvid, page, RecordingLogger()), bvid, page.cid.toString())
        assertEquals(listOf("old"), first.map { it.uuid })
        assertEquals(1, primaryHits.get())
        assertEquals(1, mirrorHits.get())

        // After submission: primary is slow (> hedgeMs), mirror is instant with stale data.
        // Read must wait for primary and never query the mirror.
        primaryMode.set(1)
        fetcher.usePrimary(bvid)
        val refreshed = SponsorBlock.parseAll(fetcher.get(bvid, page, RecordingLogger()), bvid, page.cid.toString())
        assertEquals(listOf("new", "old"), refreshed.map { it.uuid })
        assertEquals(2, primaryHits.get())
        assertEquals("must not read stale mirror after submission", 1, mirrorHits.get())

        // A primary that is down does not leave the person without segments.
        primaryMode.set(2)
        val fallback = SponsorBlock.parseAll(fetcher.get(bvid, page, RecordingLogger()), bvid, page.cid.toString())
        assertEquals(listOf("old"), fallback.map { it.uuid })
        assertEquals(2, mirrorHits.get())

        // Once the sync window expires, normal rotation resumes and falls back to mirrors on primary failure.
        now += SponsorFetcher.PRIMARY_ONLY_MS
        val afterExpiry = SponsorBlock.parseAll(fetcher.get(bvid, page, RecordingLogger()), bvid, page.cid.toString())
        assertEquals(listOf("old"), afterExpiry.map { it.uuid })
        assertEquals(3, mirrorHits.get())
    }

    @Test
    fun aServerThatFailedAndOneThatAnsweredAreNoted() {
        val down = serve { reply(503, "down") }
        val up = serve { reply(404, "") }
        val notes = BranchLog({ 0 })
        Trail.recorder = notes
        try {
            SponsorFetcher(servers = listOf(down, up), primary = down).get(bvid, page, RecordingLogger(), operation = 7)
        } finally {
            Trail.recorder = null
        }
        assertEquals(listOf(EventCode.SPONSOR_SERVER_FAILED to 7, EventCode.SPONSOR_RECOVERED to 7), notes.moments().map { it.code to it.operation })
    }
}
