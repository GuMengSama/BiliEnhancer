package io.github.bilienhancer.core

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SponsorApiTest {
    private val me = "a".repeat(36)

    /** One server that writes go to, and what it was asked, apart from its role. */
    private class Recorder(private val answer: HttpReply = HttpReply(200, "")) {
        val asked = ArrayList<Pair<String, String?>>()
        val api = SponsorApi(servers = listOf("https://p1.test"), primaryHint = "https://p1.test", transport = { method, url, body, _, _ ->
            if (url.endsWith("/api/capabilities")) HttpReply(200, """{"role":"primary","readOnly":false}""")
            else answer.also { asked += "$method ${url.removePrefix("https://p1.test/api/")}" to body }
        })
    }

    @Test
    fun everyKindOfVoteAsksForWhatItMeans() {
        val server = Recorder()
        for (vote in listOf(Vote.Up, Vote.Down, Vote.Undo, Vote.Move("intro"))) assertEquals(Sent.Accepted, server.api.vote("u&1", vote, me))
        val start = "POST voteOnSponsorTime?UUID=u%261&userID=$me&"
        assertEquals(listOf("type=1", "type=0", "type=20", "category=intro").map { start + it to null }, server.asked)
    }

    @Test
    fun aSubmissionCarriesTheVideoItsLengthAndEverySegment() {
        val server = Recorder()
        val segments = listOf(NewSegment(1.5, 20.0, "sponsor", "skip"), NewSegment(0.0, 0.0, "exclusive_access", "full"))
        assertEquals(Sent.Accepted, server.api.submit("BV1xx411c7mD", 42, 100.25, segments, me))

        val (request, body) = server.asked.single()
        assertEquals("POST skipSegments", request)
        val sent = JSONObject(body!!)
        assertEquals(
            listOf("BV1xx411c7mD", "42", me, "BiliEnhancer", "100.25"),
            listOf("videoID", "cid", "userID", "userAgent", "videoDuration").map { "${sent.get(it)}" },
        )
        val marks = sent.getJSONArray("segments").objects().map { mark ->
            val times = mark.getJSONArray("segment")
            NewSegment(times.getDouble(0), times.getDouble(1), mark.getString("category"), mark.getString("actionType"))
        }
        assertEquals(segments, marks)
    }

    @Test
    fun aNameIsSentWithTheIdItBelongsTo() {
        val server = Recorder(HttpReply(400, "taken by $me"))
        assertEquals(Sent.Refused(400, "taken by ***"), server.api.rename("小明 1", me))
        assertEquals("POST setUsername?userID=$me&username=%E5%B0%8F%E6%98%8E+1", server.asked.single().first)
    }

    @Test
    fun aLookupAsksForEverythingItReads() {
        val server = Recorder(HttpReply(200, """{"userName":"","segmentCount":0,"warnings":2,"warningReason":"乱标","banned":true}"""))
        val text = server.api.contributor("pub").getOrThrow().describe()
        assertTrue(text, listOf("还没有用户名", "2 次警告：乱标", "被封禁").all { it in text })
        assertTrue(server.asked.single().first.startsWith("GET userInfo?publicUserID=pub&values=%5B%22userName%22%2C"))
    }

    @Test
    fun aPublicIdInPlaceOfANameIsNoName() {
        val server = Recorder(HttpReply(200, """{"userName":"pub","segmentCount":0}"""))
        assertEquals("", server.api.contributor("pub").getOrThrow().name)
    }

    @Test
    fun apiRoutesWritesToPrimaryAndFallsBackOn405ReadOnlyMirror() {
        val calls = ArrayList<String>()
        val api = SponsorApi(
            servers = listOf("https://mirror.test", "https://primary.test"),
            primaryHint = "https://mirror.test",
            trustedWriteServers = setOf("https://mirror.test", "https://primary.test"),
            transport = { method, url, _, _, _ ->
                calls += "$method $url"
                when {
                    url == "https://mirror.test/api/capabilities" -> HttpReply(200, """{"role":"primary","readOnly":false}""")
                    url.startsWith("https://mirror.test/api/voteOnSponsorTime") -> HttpReply(405, """{"error":"read_only_mirror"}""")
                    url == "https://primary.test/api/capabilities" -> HttpReply(200, """{"role":"primary","readOnly":false}""")
                    url.startsWith("https://primary.test/api/voteOnSponsorTime") -> HttpReply(200, "")
                    else -> throw IOException("unexpected $url")
                }
            },
        )
        val res = api.vote("uuid-1", Vote.Up, me)
        assertEquals(Sent.Accepted, res)
        assertTrue(calls.any { it.startsWith("POST https://primary.test/api/voteOnSponsorTime") })

        calls.clear()
        val res2 = api.vote("uuid-2", Vote.Down, me)
        assertEquals(Sent.Accepted, res2)
        assertFalse(calls.any { "mirror.test" in it })
    }

    @Test
    fun apiDoesNotDuplicateWritesOn5xxOrReadTimeoutButFailsOverOnConnectError() {
        val calls = ArrayList<String>()
        val api5xx = SponsorApi(
            servers = listOf("https://p1.test", "https://p2.test"),
            primaryHint = "https://p1.test",
            trustedWriteServers = setOf("https://p1.test", "https://p2.test"),
            transport = { method, url, _, _, _ ->
                calls += "$method $url"
                when {
                    url.endsWith("/api/capabilities") -> HttpReply(200, """{"role":"primary","readOnly":false}""")
                    url.startsWith("https://p1.test/api/voteOnSponsorTime") -> HttpReply(502, "bad gateway")
                    else -> HttpReply(200, "")
                }
            },
        )
        val r502 = api5xx.vote("u1", Vote.Up, me)
        assertEquals(Sent.Refused(502, "bad gateway"), r502)
        assertFalse("must not retry p2 on 502", calls.any { "p2.test" in it })

        calls.clear()
        val apiTimeout = SponsorApi(
            servers = listOf("https://p1.test", "https://p2.test"),
            primaryHint = "https://p1.test",
            trustedWriteServers = setOf("https://p1.test", "https://p2.test"),
            transport = { method, url, _, _, _ ->
                calls += "$method $url"
                when {
                    url.endsWith("/api/capabilities") -> HttpReply(200, """{"role":"primary","readOnly":false}""")
                    url.startsWith("https://p1.test/api/voteOnSponsorTime") -> throw SocketTimeoutException("read timed out")
                    else -> HttpReply(200, "")
                }
            },
        )
        assertTrue(apiTimeout.vote("u1", Vote.Up, me) is Sent.Unanswered)
        assertFalse("must not retry p2 on post-send read timeout", calls.any { "p2.test" in it })

        calls.clear()
        val apiConnect = SponsorApi(
            servers = listOf("https://p1.test", "https://p2.test"),
            primaryHint = "https://p1.test",
            trustedWriteServers = setOf("https://p1.test", "https://p2.test"),
            transport = { method, url, _, _, _ ->
                calls += "$method $url"
                when {
                    url == "https://p1.test/api/capabilities" -> throw ConnectException("refused")
                    url == "https://p2.test/api/capabilities" -> HttpReply(200, """{"role":"primary","readOnly":false}""")
                    url.startsWith("https://p2.test/api/voteOnSponsorTime") -> HttpReply(200, "")
                    else -> HttpReply(500, "")
                }
            },
        )
        assertEquals(Sent.Accepted, apiConnect.vote("u1", Vote.Up, me))
        assertTrue(calls.any { it.startsWith("POST https://p2.test/api/voteOnSponsorTime") })
    }

    @Test
    fun readOnlyPrimaryRecoversAfterTransientTtl() {
        var now = 1_000_000L
        var readOnly = true
        val api = SponsorApi(
            servers = listOf("https://p1.test"),
            primaryHint = "https://p1.test",
            clock = { now },
            transport = { _, url, _, _, _ ->
                when {
                    url.endsWith("/api/capabilities") -> HttpReply(200, """{"role":"primary","readOnly":$readOnly}""")
                    else -> HttpReply(200, "")
                }
            },
        )
        assertFalse(api.reportViewed("u1"))
        readOnly = false
        now += SponsorApi.TRANSIENT_TTL_MS + 1
        assertTrue(api.reportViewed("u1"))
    }

    @Test
    fun userInfoRotatesOn5xxAndCaptivePortalHtmlButStopsOn4xx() {
        val calls = ArrayList<String>()
        val api = SponsorApi(
            servers = listOf("https://bad.test", "https://portal.test", "https://good.test"),
            primaryHint = "https://bad.test",
            transport = { _, url, _, _, _ ->
                calls += url
                when {
                    url.startsWith("https://bad.test/") -> HttpReply(503, "down")
                    url.startsWith("https://portal.test/") -> HttpReply(200, "<html>login</html>")
                    url.startsWith("https://good.test/") ->
                        HttpReply(200, """{"userName":"alice","segmentCount":7,"viewCount":42,"minutesSaved":12.5,"vip":true,"warnings":0,"warningReason":"","banned":false}""")
                    else -> HttpReply(404, "")
                }
            },
        )
        val info = api.contributor("pub123").getOrThrow()
        assertEquals("alice\n提交过 7 个片段，别人跳过它们 42 次，一共省下 12.5 分钟\nVIP 用户", info.describe())
        assertEquals(3, calls.size)

        val api400 = SponsorApi(
            servers = listOf("https://p1.test", "https://p2.test"),
            primaryHint = "https://p1.test",
            transport = { _, url, _, _, _ ->
                if (url.startsWith("https://p1.test")) HttpReply(400, "bad id") else HttpReply(200, "{}")
            },
        )
        assertTrue(api400.contributor("bad").isFailure)
    }

    @Test
    fun untrustedMirrorNeverReceivesWritesEvenWhenItClaimsPrimary() {
        val calls = ArrayList<String>()
        val api = SponsorApi(
            servers = listOf("https://mirror.test", "https://primary.test"),
            primaryHint = "https://primary.test",
            transport = { method, url, _, _, _ ->
                calls += "$method $url"
                when {
                    url.startsWith("https://mirror.test/") -> HttpReply(200, """{"role":"primary","readOnly":false}""")
                    url.endsWith("/api/capabilities") -> throw ConnectException("down")
                    else -> throw ConnectException("down")
                }
            },
        )
        assertTrue(api.vote("uuid-1", Vote.Up, me) is Sent.Unanswered)
        assertTrue(calls.none { it.startsWith("POST ") })
        assertTrue(calls.none { "mirror.test" in it })
    }

    @Test
    fun postSendSslExceptionDoesNotFailOverButPreSendDoes() {
        val sslCalls = ArrayList<String>()
        val ssl = SponsorApi(
            servers = listOf("https://p1.test", "https://p2.test"),
            primaryHint = "https://p1.test",
            trustedWriteServers = setOf("https://p1.test", "https://p2.test"),
            transport = { _, url, _, _, _ ->
                sslCalls += url
                when {
                    url.endsWith("/api/capabilities") -> HttpReply(200, """{"role":"primary","readOnly":false}""")
                    url.startsWith("https://p1.test/api/voteOnSponsorTime") -> throw SSLException("connection reset")
                    else -> HttpReply(200, "")
                }
            },
        )
        assertTrue(ssl.vote("u1", Vote.Up, me) is Sent.Unanswered)
        assertTrue(sslCalls.none { it.startsWith("https://p2.test/api/voteOnSponsorTime") })

        val calls = ArrayList<String>()
        val api = SponsorApi(
            servers = listOf("https://p1.test", "https://p2.test"),
            primaryHint = "https://p1.test",
            trustedWriteServers = setOf("https://p1.test", "https://p2.test"),
            transport = { _, url, _, _, _ ->
                calls += url
                when {
                    url.endsWith("/api/capabilities") -> HttpReply(200, """{"role":"primary","readOnly":false}""")
                    url.startsWith("https://p1.test/api/voteOnSponsorTime") -> throw PreSendIOException(ConnectException("refused"))
                    url.startsWith("https://p2.test/api/voteOnSponsorTime") -> HttpReply(200, "")
                    else -> HttpReply(500, url)
                }
            },
        )
        assertEquals(Sent.Accepted, api.vote("u1", Vote.Up, me))
        assertTrue(calls.any { it.startsWith("https://p2.test/api/voteOnSponsorTime") })
    }

    @Test
    fun readOnlyMirrorRequiresTheJsonErrorField() {
        val calls = ArrayList<String>()
        val api = SponsorApi(
            servers = listOf("https://p1.test", "https://p2.test"),
            primaryHint = "https://p1.test",
            trustedWriteServers = setOf("https://p1.test", "https://p2.test"),
            transport = { _, url, _, _, _ ->
                calls += url
                when {
                    url.endsWith("/api/capabilities") -> HttpReply(200, """{"role":"primary","readOnly":false}""")
                    url.startsWith("https://p1.test/api/voteOnSponsorTime") -> HttpReply(405, """{"message":"read_only_mirror"}""")
                    else -> HttpReply(200, "")
                }
            },
        )
        val res = api.vote("u1", Vote.Up, me)
        assertEquals(405, (res as Sent.Refused).code)
        assertTrue(calls.none { it.startsWith("https://p2.test/api/voteOnSponsorTime") })
    }

    @Test
    fun writeErrorsRedactPrivateUserIdButKeepPublicUserId() {
        val secret = "a".repeat(36)
        val api = SponsorApi(
            servers = listOf("https://p1.test"),
            primaryHint = "https://p1.test",
            transport = { _, url, _, _, _ ->
                when {
                    url.endsWith("/api/capabilities") -> HttpReply(200, """{"role":"primary","readOnly":false}""")
                    else -> HttpReply(400, """{"userID":"$secret","error":"bad"} userID=$secret publicUserID=abc123 privateUserId=$secret""")
                }
            },
        )
        val res = api.vote("uuid-1", Vote.Up, secret)
        val message = res.problem!!
        assertFalse(message.contains(secret))
        assertTrue(message.contains("\"userID\":\"***\""))
        assertTrue(message.contains("userID=***"))
        assertTrue(message.contains("privateUserId=***"))
        assertTrue(message.contains("publicUserID=abc123"))
    }

    @Test
    fun latePrimaryProbeDoesNotOverwriteANewerReadOnlyClassification() {
        val now = AtomicLong(10_000L)
        val posts = AtomicInteger()
        val sawFirstProbe = AtomicBoolean(false)
        val postParked = CountDownLatch(1)
        val releasePost = CountDownLatch(1)
        val probeParked = CountDownLatch(1)
        val releaseProbe = CountDownLatch(1)
        val api = SponsorApi(
            servers = listOf("https://p1.test"),
            primaryHint = "https://p1.test",
            clock = { now.get() },
            transport = { _, url, _, _, _ ->
                when {
                    url.endsWith("/api/capabilities") -> {
                        if (!sawFirstProbe.getAndSet(true)) {
                            HttpReply(200, """{"role":"primary","readOnly":false}""")
                        } else {
                            probeParked.countDown()
                            assertTrue(releaseProbe.await(5, TimeUnit.SECONDS))
                            HttpReply(200, """{"role":"primary","readOnly":false}""")
                        }
                    }
                    else -> when (posts.incrementAndGet()) {
                        1 -> HttpReply(200, "")
                        else -> {
                            postParked.countDown()
                            assertTrue(releasePost.await(5, TimeUnit.SECONDS))
                            HttpReply(405, """{"error":"read_only_mirror"}""")
                        }
                    }
                }
            },
        )
        assertTrue(api.reportViewed("u1"))
        val writerOk = AtomicBoolean(true)
        val writer = Thread { writerOk.set(api.reportViewed("u2")) }
        val prober = Thread { api.reportViewed("u3") }
        try {
            writer.start()
            assertTrue(postParked.await(5, TimeUnit.SECONDS))
            now.addAndGet(SponsorApi.MIRROR_TTL_MS + 1)
            prober.start()
            assertTrue(probeParked.await(5, TimeUnit.SECONDS))
            releasePost.countDown()
            writer.join(5_000)
            assertFalse(writer.isAlive)
            assertFalse(writerOk.get())
            releaseProbe.countDown()
            prober.join(5_000)
            assertFalse(prober.isAlive)
            assertEquals(2, posts.get())
        } finally {
            releasePost.countDown()
            releaseProbe.countDown()
        }
    }
}
