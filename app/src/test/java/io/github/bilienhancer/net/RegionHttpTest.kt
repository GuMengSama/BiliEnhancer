package io.github.bilienhancer.net

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Region
import io.github.bilienhancer.core.RegionCall
import io.github.bilienhancer.core.RegionReply
import io.github.bilienhancer.core.flags
import io.github.bilienhancer.core.regionCredential
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RegionHttpTest {
    @get:Rule val folder = TemporaryFolder()

    private val handlers = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = handlers
        start()
    }
    private val release = CountDownLatch(1)
    private val address = "http://127.0.0.1:${server.address.port}"
    private val queries = CopyOnWriteArrayList<String>()
    private val client = RegionHttp(
        sign = { params -> params.toSortedMap().entries.joinToString("&") { "${it.key}=${it.value}" } + "&sign=s" },
        accessKey = { "0123456789abcdef".repeat(2) + "CjBlonger" },
    )

    @After
    fun stop() {
        release.countDown()
        server.stop(0)
        handlers.shutdownNow()
        Config(Features.all).reload(flags())
    }

    private fun HttpExchange.reply(status: Int, body: String) {
        val bytes = body.toByteArray()
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    private fun on(path: String, handle: HttpExchange.() -> Unit) {
        server.createContext(path) {
            queries.add(it.requestURI.rawQuery.orEmpty())
            it.handle()
        }
    }

    private fun ask(
        servers: Map<Region, String>,
        path: String,
        timeoutMs: Long = 10_000,
        first: Region? = null,
        client: RegionHttp = this.client,
    ) = client.ask(servers.map { (region, server) -> RegionCall(region, server, path, mapOf("ep_id" to "1")) }, timeoutMs, first) { it is RegionReply.Ok }

    @Test
    fun theFirstGoodAnswerReturnsWithoutWaitingForASlowOne() {
        on("/slow/play") {
            release.await(10, TimeUnit.SECONDS)
            reply(200, """{"code":0}""")
        }
        on("/fast/play") { reply(200, """{"code":0,"quality":32}""") }

        val started = System.nanoTime()
        val replies = ask(mapOf(Region.HK to "$address/slow", Region.TW to "$address/fast"), "/play")

        assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started) < 5)
        assertEquals(setOf(Region.TW), replies.keys)
        assertEquals(32, (replies.getValue(Region.TW) as RegionReply.Ok).body.getInt("quality"))
    }

    @Test
    fun theFirstRegionAnswersAloneWhenItIsQuick() {
        on("/hk/play") { reply(200, """{"code":0}""") }
        on("/tw/play") { reply(200, """{"code":0}""") }

        val replies = ask(mapOf(Region.TW to "$address/tw", Region.HK to "$address/hk"), "/play", first = Region.HK)

        assertEquals(setOf(Region.HK), replies.keys)
        assertEquals(1, queries.size)
    }

    @Test
    fun theOthersAreAskedWhenTheFirstRegionRefusesOrIsSlow() {
        on("/refuse/play") { reply(200, """{"code":-10403,"message":"地区限制！"}""") }
        on("/slow/play") {
            release.await(10, TimeUnit.SECONDS)
            reply(200, """{"code":0}""")
        }
        on("/tw/play") { reply(200, """{"code":0,"quality":32}""") }

        for (first in listOf("/refuse", "/slow")) {
            val started = System.nanoTime()
            val replies = ask(mapOf(Region.HK to "$address$first", Region.TW to "$address/tw"), "/play", first = Region.HK)

            assertTrue(first, replies[Region.TW] is RegionReply.Ok)
            assertTrue(first, TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started) < 5)
        }
    }

    @Test
    fun aServerThatDoesNotAnswerInTimeIsRefused() {
        on("/play") { release.await(10, TimeUnit.SECONDS) }
        on("/refuse/play") { reply(403, """{"code":-10403,"message":"地区限制！"}""") }

        val replies = ask(mapOf(Region.HK to address, Region.TW to "$address/refuse"), "/play", timeoutMs = 700)

        assertEquals(RegionReply.Refused("请求超时"), replies[Region.HK])
        assertEquals(RegionReply.Refused("地区限制！", byServer = true), replies[Region.TW])
    }

    @Test
    fun aRequestLeftUnansweredIsSentOnceMore() {
        on("/play") {
            if (queries.size == 1) release.await(20, TimeUnit.SECONDS)
            reply(200, """{"code":0,"quality":32}""")
        }

        val started = System.nanoTime()
        val replies = ask(mapOf(Region.TH to address), "/play")

        assertEquals(32, (replies.getValue(Region.TH) as RegionReply.Ok).body.getInt("quality"))
        assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started) < 5)
        assertEquals(2, queries.size)
    }

    /** A server that limits its callers may refuse the second one at once. */
    @Test
    fun aRefusalOfTheRepeatLeavesTheFirstRequestItsTime() {
        on("/play") {
            if (queries.size == 1) {
                Thread.sleep(3_000)
                reply(200, """{"code":0,"quality":32}""")
            } else {
                reply(429, """{"code":-429,"message":"请求过于频繁"}""")
            }
        }

        assertTrue(ask(mapOf(Region.TH to address), "/play", timeoutMs = 6_000)[Region.TH] is RegionReply.Ok)
        assertEquals(2, queries.size)
    }

    @Test
    fun aRefusalOfTheRepeatIsTheAnswerWhenTheFirstRequestGetsNone() {
        on("/play") {
            if (queries.size == 1) release.await(20, TimeUnit.SECONDS)
            reply(429, """{"code":-429,"message":"请求过于频繁"}""")
        }

        val replies = ask(mapOf(Region.TH to address), "/play", timeoutMs = 3_500)

        assertEquals(RegionReply.Refused("请求过于频繁", byServer = true), replies[Region.TH])
    }

    /** Nor does anything wait for a second answer from it, which would hold a thread until the time is up. */
    @Test
    fun aSlowServerIsNotAskedAgainOnceAnotherHasTheVideo() {
        on("/slow/play") {
            release.await(20, TimeUnit.SECONDS)
            reply(200, """{"code":-10403,"message":"地区限制！"}""")
        }
        on("/fast/play") { reply(200, """{"code":0}""") }
        val before = Thread.getAllStackTraces().keys
        fun busy() = Thread.getAllStackTraces().filter { (thread, stack) ->
            thread !in before && stack.any { it.className.startsWith(RegionHttp::class.java.name) }
        }

        ask(mapOf(Region.HK to "$address/slow", Region.TW to "$address/fast"), "/play", timeoutMs = 20_000)
        Thread.sleep(3_000)

        assertEquals(2, queries.size)
        assertTrue(busy().isNotEmpty())
        release.countDown()
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (busy().isNotEmpty() && System.nanoTime() < until) Thread.sleep(20)
        assertEquals(emptySet<Thread>(), busy().keys)
    }

    @Test
    fun aRedirectIsNotFollowed() {
        val followed = CountDownLatch(1)
        on("/play") {
            responseHeaders.add("Location", "$address/elsewhere")
            sendResponseHeaders(302, -1)
            close()
        }
        on("/elsewhere") {
            followed.countDown()
            reply(200, """{"code":0}""")
        }

        assertEquals(RegionReply.Refused("HTTP 302"), ask(mapOf(Region.HK to address), "/play")[Region.HK])
        assertEquals(1L, followed.count)
    }

    @Test
    fun aSelfSignedServerIsRefusedEvenAfterTheHostTrustsEverything() = withSelfSignedServer(folder.root) { url, requests ->
        assertEquals(RegionReply.Refused("TLS 握手失败"), ask(mapOf(Region.HK to url), "/play")[Region.HK])
        assertEquals(emptyList<String>(), requests)
    }

    @Test
    fun theCredentialIsSentOnlyWhenSwitchedOnAndCutTo32Characters() {
        on("/play") { reply(200, """{"code":0}""") }
        val config = Config(Features.all)

        ask(mapOf(Region.HK to address), "/play")
        config.reload(flags(booleans = mapOf(regionCredential.key to true), strings = mapOf(Region.HK.server.key to address)))
        ask(mapOf(Region.HK to address), "/play")

        val without = "area=hk&ep_id=1&sign=s"
        assertEquals(listOf(without, "access_key=0123456789abcdef0123456789abcdef&area=hk&ep_id=1&sign=s"), queries.toList())
    }

    /** A search waits for Bilibili's own reply before it asks, and the person may change the address meanwhile. */
    @Test
    fun aServerThatIsNoLongerSetDoesNotGetTheCredential() {
        on("/play") { reply(200, """{"code":0}""") }
        val config = Config(Features.all)

        for (now in listOf("", "https://other.example.com")) {
            config.reload(flags(booleans = mapOf(regionCredential.key to true), strings = mapOf(Region.HK.server.key to now)))
            ask(mapOf(Region.HK to address), "/play")
        }

        assertEquals(List(2) { "area=hk&ep_id=1&sign=s" }, queries.toList())
    }

    @Test
    fun aChangeOfMindWhileTheCredentialIsLookedUpKeepsItBack() {
        on("/play") { reply(200, """{"code":0}""") }
        val config = Config(Features.all)
        fun set(credential: Boolean, server: String) =
            config.reload(flags(booleans = mapOf(regionCredential.key to credential), strings = mapOf(Region.HK.server.key to server)))

        for ((credential, server) in listOf(false to address, true to "https://other.example.com")) {
            set(true, address)
            val client = RegionHttp(
                sign = { params -> params.keys.sorted().joinToString("&") },
                accessKey = {
                    set(credential, server)
                    "key"
                },
            )
            ask(mapOf(Region.HK to address), "/play", client = client)
        }

        assertEquals(List(2) { "area&ep_id" }, queries.toList())
    }

    @Test
    fun aRequestSaysThatTheKeyIsTheAndroidAppsWhateverAppItNames() {
        val platforms = CopyOnWriteArrayList<String>()
        on("/play") {
            platforms += requestHeaders.getFirst("platform-from-biliroaming")
            reply(200, """{"code":0}""")
        }

        ask(mapOf(Region.TH to address), "/play")

        assertEquals(listOf("android"), platforms.toList())
    }

    @Test
    fun anOversizedReplyAndAFailingSignerAreRefusedWithoutThrowing() {
        on("/play") { reply(200, " ".repeat(3 * 1024 * 1024)) }

        assertEquals(RegionReply.Refused("网络错误"), ask(mapOf(Region.HK to address), "/play")[Region.HK])

        val unsigned = RegionHttp(sign = { error("no signer") }, accessKey = { null })
        val replies = ask(mapOf(Region.HK to address), "/play", client = unsigned)
        assertEquals(RegionReply.Refused("签名失败"), replies[Region.HK])
    }
}
