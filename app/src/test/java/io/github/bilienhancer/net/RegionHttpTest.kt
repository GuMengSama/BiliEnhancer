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
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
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
    private val client = client()

    /** Unless a test is about them, the waits outlast it, so that a slow machine sends no request the test does not expect. */
    private fun client(
        headStartMs: Long = 60_000,
        patienceMs: Long = 60_000,
        sign: (Map<String, String>) -> String = { params -> params.toSortedMap().entries.joinToString("&") { "${it.key}=${it.value}" } + "&sign=s" },
        accessKey: () -> String? = { "0123456789abcdef".repeat(2) + "CjBlonger" },
        enabled: () -> Boolean = { true },
    ) = RegionHttp(enabled, sign, accessKey, headStartMs, patienceMs)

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

    /** [handle] also gets which request this is, from 1. */
    private fun on(path: String, handle: HttpExchange.(Int) -> Unit) {
        server.createContext(path) {
            val nth = synchronized(queries) {
                queries.add(it.requestURI.rawQuery.orEmpty())
                queries.size
            }
            it.handle(nth)
        }
    }

    private fun ask(
        servers: Map<Region, String>,
        path: String,
        timeoutMs: Long = 10_000,
        first: Region? = null,
        client: RegionHttp = this.client,
        usable: (Region, RegionReply) -> Boolean = { _, reply -> reply is RegionReply.Ok },
    ): Map<Region, RegionReply> {
        set(servers)
        return askAsSet(servers, path, timeoutMs, first, client, usable)
    }

    /** Like [ask], for a test that has its own settings. */
    private fun askAsSet(
        servers: Map<Region, String>,
        path: String,
        timeoutMs: Long = 10_000,
        first: Region? = null,
        client: RegionHttp = this.client,
        usable: (Region, RegionReply) -> Boolean = { _, reply -> reply is RegionReply.Ok },
    ) = client.ask(servers.map { (region, server) -> RegionCall(region, server, path, mapOf("ep_id" to "1")) }, timeoutMs, first, usable = usable)

    /** Past the settings' own check, which allows no path in an address. */
    private fun set(servers: Map<Region, String>, credential: Boolean = false) {
        for (region in Region.entries) region.server.value = servers[region].orEmpty()
        regionCredential.value = credential
    }

    @Test
    fun theFirstGoodAnswerReturnsWithoutWaitingForASlowOne() {
        on("/slow/play") {
            release.await(10, TimeUnit.SECONDS)
            reply(200, """{"code":0}""")
        }
        on("/fast/play") { reply(200, """{"code":0,"quality":32}""") }

        val replies = ask(mapOf(Region.HK to "$address/slow", Region.TW to "$address/fast"), "/play")

        assertEquals("a region waited for is there too, as refused", setOf(Region.TW), replies.keys)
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

        for ((first, headStartMs) in listOf("/refuse" to 60_000L, "/slow" to 200L)) {
            val replies = ask(mapOf(Region.HK to "$address$first", Region.TW to "$address/tw"), "/play", first = Region.HK, client = client(headStartMs))

            assertTrue(first, replies[Region.TW] is RegionReply.Ok)
        }
    }

    @Test
    fun aServerThatDoesNotAnswerInTimeIsRefused() {
        on("/play") { release.await(10, TimeUnit.SECONDS) }
        on("/refuse/play") { reply(403, """{"code":-10403,"message":"地区限制！"}""") }

        val replies = ask(mapOf(Region.HK to address, Region.TW to "$address/refuse"), "/play", timeoutMs = 3_000)

        assertEquals(RegionReply.Refused("请求超时"), replies[Region.HK])
        assertEquals(RegionReply.Refused("地区限制！", byServer = true), replies[Region.TW])
    }

    @Test
    fun aRequestLeftUnansweredIsSentOnceMore() {
        on("/play") { nth ->
            if (nth == 1) release.await(20, TimeUnit.SECONDS)
            reply(200, """{"code":0,"quality":32}""")
        }

        val replies = ask(mapOf(Region.TH to address), "/play", client = client(patienceMs = 200))

        assertEquals(32, (replies.getValue(Region.TH) as RegionReply.Ok).body.getInt("quality"))
        assertEquals(2, queries.size)
    }

    /** A server that limits its callers may refuse the second one at once. */
    @Test
    fun aRefusalOfTheRepeatLeavesTheFirstRequestItsTime() {
        val refused = CountDownLatch(1)
        on("/play") { nth ->
            if (nth == 1) {
                refused.await(20, TimeUnit.SECONDS)
                // For the refusal to arrive first.
                Thread.sleep(200)
                reply(200, """{"code":0,"quality":32}""")
            } else {
                reply(429, """{"code":-429,"message":"请求过于频繁"}""")
                refused.countDown()
            }
        }

        assertTrue(ask(mapOf(Region.TH to address), "/play", client = client(patienceMs = 200))[Region.TH] is RegionReply.Ok)
        assertEquals(2, queries.size)
    }

    @Test
    fun aRefusalOfTheRepeatIsTheAnswerWhenTheFirstRequestGetsNone() {
        on("/play") { nth ->
            if (nth == 1) release.await(20, TimeUnit.SECONDS)
            reply(429, """{"code":-429,"message":"请求过于频繁"}""")
        }

        val replies = ask(mapOf(Region.TH to address), "/play", timeoutMs = 3_000, client = client(patienceMs = 200))

        assertEquals(RegionReply.Refused("请求过于频繁", byServer = true), replies[Region.TH])
    }

    /** A server may send only a preview the second time. */
    @Test
    fun anUnusableAnswerToTheRepeatLeavesTheFirstRequestItsTime() {
        val repeated = CountDownLatch(1)
        on("/play") { nth ->
            if (nth == 1) {
                repeated.await(20, TimeUnit.SECONDS)
                // For the other to arrive first.
                Thread.sleep(200)
                reply(200, """{"code":0,"quality":32}""")
            } else {
                reply(200, """{"code":0,"is_preview":1}""")
                repeated.countDown()
            }
        }

        val replies = ask(mapOf(Region.HK to address), "/play", client = client(patienceMs = 200)) { _, reply -> reply is RegionReply.Ok && reply.body.has("quality") }

        assertEquals(32, (replies.getValue(Region.HK) as RegionReply.Ok).body.optInt("quality"))
    }

    @Test
    fun anUnusableAnswerIsTheAnswerWhenTheOtherRequestGetsNone() {
        on("/play") { nth ->
            if (nth == 1) release.await(20, TimeUnit.SECONDS)
            reply(200, """{"code":0,"is_preview":1}""")
        }

        val replies = ask(mapOf(Region.HK to address), "/play", timeoutMs = 3_000, client = client(patienceMs = 200)) { _, _ -> false }

        assertTrue((replies.getValue(Region.HK) as RegionReply.Ok).body.has("is_preview"))
    }

    @Test
    fun aSearchHasTheRepliesOfEveryRegion() {
        on("/hk/play") { reply(200, """{"code":0}""") }
        on("/tw/play") {
            Thread.sleep(300)
            reply(200, """{"code":0}""")
        }
        val servers = mapOf(Region.HK to "$address/hk", Region.TW to "$address/tw")
        set(servers)

        val replies = client.ask(servers.map { (region, server) -> RegionCall(region, server, "/play", emptyMap()) }, 10_000, all = true)

        assertTrue(replies.toString(), servers.keys.all { replies[it] is RegionReply.Ok })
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

        ask(mapOf(Region.HK to "$address/slow", Region.TW to "$address/fast"), "/play", timeoutMs = 20_000, client = client(patienceMs = 3_000))
        Thread.sleep(3_500)

        assertEquals(2, queries.size)
        assertTrue(busy().isNotEmpty())
        release.countDown()
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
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

        for (credential in listOf(false, true)) {
            set(mapOf(Region.HK to address), credential)
            askAsSet(mapOf(Region.HK to address), "/play")
        }

        val without = "area=hk&ep_id=1&sign=s"
        assertEquals(listOf(without, "access_key=0123456789abcdef0123456789abcdef&area=hk&ep_id=1&sign=s"), queries.toList())
    }

    private val withdrawn = RegionReply.Refused("设置已更改")

    /** A search waits for Bilibili's own reply before it asks, and the person may change the address meanwhile. */
    @Test
    fun aServerThatIsNoLongerSetGetsNothing() {
        on("/play") { reply(200, """{"code":0}""") }

        for (now in listOf(emptyMap(), mapOf(Region.HK to "https://other.example.com"), mapOf(Region.TW to address))) {
            set(now, credential = true)
            assertEquals(withdrawn, askAsSet(mapOf(Region.HK to address), "/play")[Region.HK])
        }

        assertEquals(emptyList<String>(), queries.toList())
    }

    /** Each of the checks in turn is the first to find the feature off. */
    @Test
    fun nothingIsSentOnceTheFeatureIsOff() {
        on("/play") { reply(200, """{"code":0}""") }
        set(mapOf(Region.HK to address), credential = true)
        var passed = 0

        while (true) {
            var checks = 0
            val client = client(enabled = { checks++ < passed })
            val reply = askAsSet(mapOf(Region.HK to address), "/play", client = client)[Region.HK]
            if (checks <= passed) break
            assertEquals("off after $passed checks", withdrawn, reply)
            assertEquals("off after $passed checks", 0, queries.size)
            passed++
        }

        assertTrue(passed > 0)
        assertEquals("on throughout", 1, queries.size)
    }

    @Test
    fun theOtherRegionsAndTheRepeatAreNotAskedOnceTheFeatureIsOff() {
        val arrived = CountDownLatch(1)
        on("/play") {
            arrived.countDown()
            release.await(20, TimeUnit.SECONDS)
        }
        val on = AtomicBoolean(true)
        val both = mapOf(Region.HK to address, Region.TW to address)
        val client = client(headStartMs = 1_000, patienceMs = 1_500, enabled = on::get)
        val switch = thread {
            arrived.await(20, TimeUnit.SECONDS)
            on.set(false)
        }

        val replies = ask(both, "/play", timeoutMs = 3_000, first = Region.HK, client = client)

        switch.join()
        assertEquals(withdrawn, replies[Region.TW])
        assertEquals("only the one sent before", listOf("area=hk&ep_id=1&sign=s"), queries.toList())
    }

    @Test
    fun aChangeOfMindWhileTheCredentialIsLookedUpKeepsItBack() {
        on("/play") { reply(200, """{"code":0}""") }

        for ((credential, server) in listOf(false to address, true to "https://other.example.com")) {
            set(mapOf(Region.HK to address), credential = true)
            val client = client(accessKey = {
                set(mapOf(Region.HK to server), credential)
                "key"
            })
            askAsSet(mapOf(Region.HK to address), "/play", client = client)
        }

        assertEquals("the second address is no longer set", listOf("area=hk&ep_id=1&sign=s"), queries.toList())
    }

    @Test
    fun aQuerySignedWithTheCredentialIsNotSentOnceThatIsSwitchedOff() {
        on("/play") { reply(200, """{"code":0}""") }
        val servers = mapOf(Region.HK to address)
        set(servers, credential = true)
        val client = client(sign = { params ->
            set(servers, credential = false)
            params.keys.sorted().joinToString("&")
        })

        assertEquals(withdrawn, askAsSet(servers, "/play", client = client)[Region.HK])
        assertEquals(emptyList<String>(), queries.toList())

        askAsSet(servers, "/play", client = client)
        assertEquals("a query without it goes out", listOf("area&ep_id"), queries.toList())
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

        val unsigned = client(sign = { error("no signer") }, accessKey = { null })
        val replies = ask(mapOf(Region.HK to address), "/play", client = unsigned)
        assertEquals(RegionReply.Refused("签名失败"), replies[Region.HK])
    }
}
