package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Bvid
import io.github.bilienhancer.core.Marks
import io.github.bilienhancer.core.VideoPage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SponsorLookupsTest {
    private val executor = Executors.newSingleThreadExecutor()
    private var now = 0L
    private var downloads = 0
    private val first = VideoPage(170001, 1)
    private val second = first.copy(cid = 2)
    private val body = """[{"videoID":"${Bvid.of(first.aid)}","segments":[
        {"cid":"1","segment":[0,10],"category":"sponsor","UUID":"a"},
        {"cid":"2","segment":[5,15],"category":"intro","UUID":"b"}
    ]}]"""

    @After
    fun close() {
        executor.shutdownNow()
    }

    private fun SponsorLookups.get(page: VideoPage): SponsorLookups.Data {
        val lease = acquire(page)
        return try {
            lease.result.get(3, TimeUnit.SECONDS)
        } finally {
            lease.release()
        }
    }

    @Test
    fun playbackAndListShareOneRequestAndSiblingPagesStayIsolated() {
        val start = CountDownLatch(1)
        val lookups = SponsorLookups(executor, { now }) { _, _, _ ->
            downloads++
            start.await()
            body
        }
        val player = lookups.acquire(first)
        val dialog = lookups.acquire(first)
        assertSame(player.result, dialog.result)
        player.release()
        player.release()
        assertFalse(dialog.result.isCancelled)
        start.countDown()
        assertEquals("a", dialog.result.get(3, TimeUnit.SECONDS).raw.single().uuid)
        dialog.release()
        assertEquals(5_000, lookups.get(second).marks.segments.single().start)
        assertEquals("b", lookups.get(second).raw.single().uuid)
        assertEquals(1, downloads)
        now += 300_000
        lookups.get(first)
        assertEquals(2, downloads)
    }

    @Test
    fun anEmptyResultIsCachedBrieflyAndSubmissionInvalidatesIt() {
        val lookups = SponsorLookups(executor, { now }) { _, _, _ -> downloads++; "[]" }
        assertEquals(Marks.NONE, lookups.get(first).marks)
        now += 59_999
        assertTrue(lookups.get(first).raw.isEmpty())
        assertEquals(1, downloads)
        now++
        lookups.get(first)
        assertEquals(2, downloads)
        lookups.invalidate(first)
        lookups.get(first)
        assertEquals(3, downloads)
    }

    @Test
    fun aFreshSiblingReplyOverridesAnEarlierMiss() {
        val lookups = SponsorLookups(executor, { now }) { _, _, _ ->
            if (++downloads == 1) "[]" else body
        }
        assertTrue(lookups.get(first).raw.isEmpty())
        assertEquals("b", lookups.get(second).raw.single().uuid)
        assertEquals("a", lookups.get(first).raw.single().uuid)
        assertEquals(2, downloads)
    }

    @Test
    fun submissionPreventsAnOlderSiblingRequestFromRepopulatingTheCache() {
        val started = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val lookups = SponsorLookups(executor, { now }) { _, _, _ ->
            downloads++
            started.countDown()
            resume.await()
            body
        }
        val other = lookups.acquire(second)
        assertTrue(started.await(3, TimeUnit.SECONDS))
        lookups.invalidate(first)
        resume.countDown()
        assertEquals("b", other.result.get(3, TimeUnit.SECONDS).raw.single().uuid)
        other.release()
        assertEquals("a", lookups.get(first).raw.single().uuid)
        assertEquals(2, downloads)
    }

    @Test
    fun leavingInterruptsAnAbandonedRequestAndTheNextPageCanLoad() {
        val started = CountDownLatch(1)
        val interrupted = CountDownLatch(1)
        val lookups = SponsorLookups(executor, { now }) { _, page, _ ->
            if (page == first) {
                started.countDown()
                try {
                    CountDownLatch(1).await()
                } catch (e: InterruptedException) {
                    interrupted.countDown()
                    throw e
                }
            }
            body
        }
        val abandoned = lookups.acquire(first)
        assertTrue(started.await(3, TimeUnit.SECONDS))
        abandoned.release()
        assertTrue(interrupted.await(3, TimeUnit.SECONDS))
        assertTrue(abandoned.result.isCancelled)
        assertEquals("b", lookups.get(second).raw.single().uuid)
    }
}
