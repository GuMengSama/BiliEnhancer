package io.github.bilienhancer.hook

import io.github.bilienhancer.core.OriginalVideoCard
import io.github.bilienhancer.core.RecommendationDetails
import io.github.bilienhancer.core.RecommendationQuery.Detail
import io.github.bilienhancer.core.RecommendationQuery.Uploader
import io.github.bilienhancer.core.RecommendationQuery.Video
import io.github.bilienhancer.net.BiliWebHttp
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationLookupsTest {
    @Test
    fun originalNeedsMatchingAidAndBothTitleAndCover() {
        val body = """{"code":0,"data":{"aid":42,"title":"清唱版","pic":"http://i0.hdslb.com/bfs/archive/test.jpg","pubdate":123}}"""
        fun parse(text: String) = BiliWebHttp.parseRecommendationDetails(Video(42), text)
        val card = OriginalVideoCard("清唱版", "https://i0.hdslb.com/bfs/archive/test.jpg")
        assertEquals(RecommendationDetails(null, 123, card), parse(body))
        assertNull(parse(body.replace("42", "43")))
        assertEquals(RecommendationDetails(null, 123), parse(body.replace("清唱版", " ")))
        assertNull(parse(body.replace("hdslb.com", "example.org"))?.original)
        assertNull(parse(body.replace("pic", "missing"))?.original)
    }

    @Test
    fun parsesOnlyTheRequestedVideoAndDistinguishesZeroFromMissingLevel() {
        fun parse(body: String) = BiliWebHttp.parseRecommendationDetails(Detail(123), body)
        val body = """{"code":0,"data":{"View":{"aid":123,"pubdate":1762570800},"Card":{"card":{"level_info":{"current_level":0}}}}}"""
        assertEquals(RecommendationDetails(0, 1762570800), parse(body))
        assertEquals(RecommendationDetails(null, 1762570800), parse(body.replace("current_level", "other")))
        assertNull(parse(body.replace("123", "124")))
        assertNull(parse(body.replace("code\":0", "code\":-1")))
        assertNull(parse("""{"code":-404}"""))
        assertNull(parse("bad json"))
    }

    @Test
    fun lightweightEndpointsCheckTheReturnedIdentity() {
        val video = """{"code":0,"data":{"aid":42,"pubdate":1678901234}}"""
        val card = """{"code":0,"data":{"card":{"mid":"42","level_info":{"current_level":5}}}}"""
        assertEquals(RecommendationDetails(null, 1678901234), BiliWebHttp.parseRecommendationDetails(Video(42), video))
        assertEquals(RecommendationDetails(5, null), BiliWebHttp.parseRecommendationDetails(Uploader(42), card))
        assertNull(BiliWebHttp.parseRecommendationDetails(Video(1), video))
        assertNull(BiliWebHttp.parseRecommendationDetails(Uploader(1), card))
    }

    @Test(timeout = 5000)
    fun mainThreadDoesNotWaitAndConcurrentPagesShareLookups() {
        val calls = AtomicInteger()
        val gate = CountDownLatch(1)
        val started = CountDownLatch(1)
        val info = RecommendationDetails(5, 123L)
        var main = true
        val client = RecommendationLookups(fetch = {
            calls.incrementAndGet()
            started.countDown()
            gate.await()
            if (it == Detail(2)) error("offline")
            info
        }, onMain = { main })
        try {
            assertTrue(client.lookup(setOf(Detail(1))).isEmpty())
            assertTrue(started.await(2, TimeUnit.SECONDS))
            assertTrue(client.lookup(setOf(Detail(1))).isEmpty())
        } finally {
            gate.countDown()
        }
        main = false
        repeat(2) { assertEquals(mapOf(Detail(1) to info), client.lookup(setOf(Detail(1), Detail(2)))) }
        assertEquals(2, calls.get())
    }

    @Test
    fun onlyExplicitRateLimitsPauseOtherRequests() {
        val calls = AtomicInteger()
        val client = RecommendationLookups(fetch = {
            calls.incrementAndGet()
            if (it == Detail(5)) BiliWebHttp.parseRecommendationDetails(it, """{"code":-412}""") else null
        }, onMain = { false })
        assertTrue(client.lookup((1L..4L).map(::Detail).toSet()).isEmpty())
        assertTrue(client.lookup(setOf(Detail(5))).isEmpty())
        assertTrue(client.lookup(setOf(Detail(6))).isEmpty())
        assertEquals(5, calls.get())
    }

    @Test(timeout = 3000)
    fun slowLookupsShareOneDeadline() {
        val gate = CountDownLatch(1)
        val client = RecommendationLookups(fetch = { gate.await(); null }, onMain = { false }, budgetMs = 50)
        try {
            assertTrue(client.lookup((1L..100L).map(::Detail).toSet()).isEmpty())
        } finally {
            gate.countDown()
        }
    }
}
