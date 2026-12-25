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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SponsorContributorTest {
    @Test
    fun userIdValidationAndGenerationMatchServerRules() {
        val generated = SponsorContributor.generateUserId()
        assertEquals(SponsorContributor.GENERATED_USER_ID_LENGTH, generated.length)
        assertEquals(UserIdCheck.OK, SponsorContributor.checkUserId(generated))
        assertEquals(UserIdCheck.TOO_SHORT, SponsorContributor.checkUserId("abc"))
        assertEquals(UserIdCheck.INVALID_CHARACTERS, SponsorContributor.checkUserId("abcd efgh"))
        assertEquals(UserIdCheck.BELOW_SERVER_MINIMUM, SponsorContributor.checkUserId("abcd"))
        assertEquals(UserIdCheck.BELOW_SERVER_MINIMUM, SponsorContributor.checkUserId("a".repeat(29)))
        assertEquals(UserIdCheck.OK, SponsorContributor.checkUserId("a".repeat(30)))

        assertTrue(SponsorContributor.isStorableUserId(""))
        assertTrue(SponsorContributor.isStorableUserId("abcd"))
        assertFalse(SponsorContributor.isStorableUserId("abc"))
        assertFalse(SponsorContributor.isStorableUserId("ab cd ef"))

        assertEquals(IdChangeCheck.Unchanged, SponsorContributor.checkNewUserId("abcd", " abcd "))
        assertTrue(SponsorContributor.checkNewUserId("abcd", "ab") is IdChangeCheck.Rejected)
        val shortReady = SponsorContributor.checkNewUserId("abcd", "efgh") as IdChangeCheck.Ready
        assertNotNull(shortReady.warning)
        val fullReady = SponsorContributor.checkNewUserId("abcd", "a".repeat(36)) as IdChangeCheck.Ready
        assertNull(fullReady.warning)
    }

    @Test
    fun publicUserIdIsDeterministic64CharLowercaseHex() {
        val pub1 = SponsorContributor.publicUserId("test-private-user-id-1234567890")
        val pub2 = SponsorContributor.publicUserId("test-private-user-id-1234567890")
        assertEquals(pub1, pub2)
        assertEquals(64, pub1.length)
        assertTrue(pub1.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun timeFormatAndParseRoundTrip() {
        assertEquals("0:00.0", SponsorContributor.formatTime(0))
        assertEquals("1:23.5", SponsorContributor.formatTime(83_500))
        assertEquals("10:05.2", SponsorContributor.formatTime(605_240))
        assertEquals(42.5, SponsorContributor.parseTime("42.5")!!, 1e-6)
        assertEquals(83.5, SponsorContributor.parseTime("1:23.5")!!, 1e-6)
        assertEquals(3661.2, SponsorContributor.parseTime("1:01:01.2")!!, 1e-6)
        assertNull(SponsorContributor.parseTime(""))
        assertNull(SponsorContributor.parseTime("1:65"))
        assertNull(SponsorContributor.parseTime("1:2:3:4"))
        assertNull(SponsorContributor.parseTime("-5"))
    }

    @Test
    fun submissionValidationChecksMinDurationPoiCoverageAndJumpscareAction() {
        val sponsor = SponsorContributor.categoryOf("sponsor")!!
        val padding = SponsorContributor.categoryOf("padding")!!
        val poi = SponsorContributor.categoryOf("poi_highlight")!!
        val jumpscare = SponsorContributor.categoryOf("jumpscare")!!

        val tooShort = SponsorContributor.validateSubmission(listOf(SegmentDraft(sponsor, "skip", "10", "10.5")), 100.0)
        assertNotNull(tooShort.error)

        val earlyPoi = SponsorContributor.validateSubmission(listOf(SegmentDraft(poi, "poi", "1.5", "1.5")), 100.0)
        assertNotNull(earlyPoi.error)
        val validPoi = SponsorContributor.validateSubmission(listOf(SegmentDraft(poi, "poi", "25", "25")), 100.0)
        assertNull(validPoi.error)
        assertEquals(listOf(NewSegment(25.0, 25.0, "poi_highlight", "poi")), validPoi.segments)

        val overCoverage = SponsorContributor.validateSubmission(listOf(SegmentDraft(sponsor, "skip", "0", "85")), 100.0)
        assertNotNull(overCoverage.error)

        val paddingOk = SponsorContributor.validateSubmission(listOf(SegmentDraft(padding, "skip", "0", "90")), 100.0)
        assertNull(paddingOk.error)

        assertEquals(listOf("mute"), jumpscare.submittableActions)
        val jumpscareOk = SponsorContributor.validateSubmission(listOf(SegmentDraft(jumpscare, "mute", "12", "15")), 100.0)
        assertNull(jumpscareOk.error)
        assertEquals("mute", jumpscareOk.segments.single().actionType)
    }

    @Test
    fun duplicateDetectionCatchesHighOverlapFullAndNearbyPoi() {
        val existing = listOf(
            RawSegment(10.0, 30.0, "1", "u1", "sponsor", "skip", 100.0, 0, 5),
            RawSegment(50.0, 50.0, "1", "u2", "poi_highlight", "poi", 100.0, 0, 2),
        )
        assertNotNull(SponsorContributor.findDuplicateWarning(listOf(NewSegment(11.0, 29.0, "sponsor", "skip")), existing))
        assertNull(SponsorContributor.findDuplicateWarning(listOf(NewSegment(35.0, 50.0, "sponsor", "skip")), existing))
        assertNotNull(SponsorContributor.findDuplicateWarning(listOf(NewSegment(51.0, 51.0, "poi_highlight", "poi")), existing))
        assertNull(SponsorContributor.findDuplicateWarning(listOf(NewSegment(60.0, 60.0, "poi_highlight", "poi")), existing))
    }

    @Test
    fun changeableCategoriesExcludeFullAndPoiAndMatchSameActionType() {
        val forSkip = SponsorContributor.changeableCategories("sponsor", "skip").map { it.key }
        assertTrue("intro" in forSkip)
        assertFalse("sponsor" in forSkip)
        assertFalse("poi_highlight" in forSkip)
        assertFalse("exclusive_access" in forSkip)

        assertEquals(emptyList<CategorySpec>(), SponsorContributor.changeableCategories("sponsor", "full"))
        assertEquals(emptyList<CategorySpec>(), SponsorContributor.changeableCategories("selfpromo", "full"))
        assertEquals(emptyList<CategorySpec>(), SponsorContributor.changeableCategories("poi_highlight", "poi"))
    }

    @Test
    fun actionLabelDistinguishesSkippedJumpscareMuteFromIgnoredMute() {
        assertEquals("静音（按跳过处理）", SponsorContributor.actionLabel("mute", "jumpscare"))
        assertEquals("静音（不支持，已忽略）", SponsorContributor.actionLabel("mute", "sponsor"))
        assertEquals("静音（不支持，已忽略）", SponsorContributor.actionLabel("mute", "intro"))
        assertEquals("跳过", SponsorContributor.actionLabel("skip", "sponsor"))
        assertEquals("整段标签", SponsorContributor.actionLabel("full", "sponsor"))
        assertEquals("精彩时刻", SponsorContributor.actionLabel("poi", "poi_highlight"))
    }

    @Test
    fun voteMessagesDistinguishUndoCategoryChangeAndTentativeVote() {
        val api = SponsorApi(
            servers = listOf("https://p1.test"),
            primaryHint = "https://p1.test",
            transport = { _, url, _, _, _ ->
                if (url.endsWith("/api/capabilities")) {
                    HttpReply(200, """{"role":"primary","readOnly":false}""")
                } else {
                    HttpReply(200, "")
                }
            },
        )
        val userId = "a".repeat(36)
        assertEquals("已撤销投票", api.vote("u1", userId, type = VoteType.UNDO).message)
        assertEquals("已提交改分类", api.vote("u1", userId, category = "intro").message)
        for (type in listOf(VoteType.UPVOTE, VoteType.DOWNVOTE)) {
            val msg = api.vote("u1", userId, type = type).message
            assertFalse(msg, msg.contains("投票成功"))
            assertTrue(msg, msg.contains("已提交") && msg.contains("不计票"))
        }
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
        val res = api.vote("uuid-1", "a".repeat(36), type = VoteType.UPVOTE)
        assertTrue(res.success)
        assertTrue(calls.any { it.startsWith("POST https://primary.test/api/voteOnSponsorTime") })

        calls.clear()
        val res2 = api.vote("uuid-2", "a".repeat(36), type = VoteType.DOWNVOTE)
        assertTrue(res2.success)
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
        val r502 = api5xx.vote("u1", "a".repeat(36), type = VoteType.UPVOTE)
        assertFalse(r502.success)
        assertEquals(502, r502.httpCode)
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
        assertFalse(apiTimeout.vote("u1", "a".repeat(36), type = VoteType.UPVOTE).success)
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
        assertTrue(apiConnect.vote("u1", "a".repeat(36), type = VoteType.UPVOTE).success)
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
        val info = api.getUserInfo("pub123").getOrThrow()
        assertEquals("alice", info.userName)
        assertTrue(SponsorContributor.formatUserInfo(info).contains("alice"))
        assertEquals(3, calls.size)

        val api400 = SponsorApi(
            servers = listOf("https://p1.test", "https://p2.test"),
            primaryHint = "https://p1.test",
            transport = { _, url, _, _, _ ->
                if (url.startsWith("https://p1.test")) HttpReply(400, "bad id") else HttpReply(200, "{}")
            },
        )
        assertTrue(api400.getUserInfo("bad").isFailure)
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
        assertFalse(api.vote("uuid-1", "a".repeat(36), type = VoteType.UPVOTE).success)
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
        assertFalse(ssl.vote("u1", "a".repeat(36), type = VoteType.UPVOTE).success)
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
        assertTrue(api.vote("u1", "a".repeat(36), type = VoteType.UPVOTE).success)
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
        val res = api.vote("u1", "a".repeat(36), type = VoteType.UPVOTE)
        assertFalse(res.success)
        assertEquals(405, res.httpCode)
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
        val res = api.vote("uuid-1", secret, type = VoteType.UPVOTE)
        assertFalse(res.success)
        assertFalse(res.message.contains(secret))
        assertTrue(res.message.contains("\"userID\":\"***\""))
        assertTrue(res.message.contains("userID=***"))
        assertTrue(res.message.contains("privateUserId=***"))
        assertTrue(res.message.contains("publicUserID=abc123"))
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
