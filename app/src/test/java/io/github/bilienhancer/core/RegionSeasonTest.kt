package io.github.bilienhancer.core

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionSeasonTest : RegionTest() {
    /** The server answers a request sent once more with less than the first, at times. */
    @Test
    fun aReplyWithoutEpisodesIsNoSeason() {
        val season = RegionReply.of(200, resourceText("region/season-th.json"))
        val servers = serve(Region.TH to season)
        router(Region.TH).prepareMoss("${Viewunite.SERVICE}/View", proto { message(9) { string(1, "season_id"); string(2, "37976") } })!!.recover(-404)

        val usable = servers.asked.single().usable

        assertTrue(usable(Region.TH, season))
        assertFalse(usable(Region.TH, RegionReply.of(200, """{"code":0,"result":{}}""")))
    }

    /** They ask for it at the same moment when a link to a season opens. */
    @Test
    fun thePageAndThePlayerShareOneRequestForTheSeason() {
        val asked = CopyOnWriteArrayList<String>()
        val arrived = CountDownLatch(1)
        val release = CountDownLatch(1)
        RegionUnlock.servers = object : RegionServers {
            override fun ask(calls: List<RegionCall>, timeoutMs: Long, first: Region?, all: Boolean, usable: (Region, RegionReply) -> Boolean): Map<Region, RegionReply> {
                val path = calls.single().path
                asked += path.substringAfterLast('/')
                if (!path.endsWith("season")) return mapOf(Region.TH to RegionReply.Ok(JSONObject(resourceText("region/playurl-th.json"))))
                arrived.countDown()
                assertTrue(release.await(5, TimeUnit.SECONDS))
                return mapOf(Region.TH to RegionReply.of(200, resourceText("region/season-th.json")))
            }
        }
        val router = router(Region.TH)
        val seasonId = proto { string(1, "season_id"); string(2, "37976") }
        val page = router.prepareMoss("${Viewunite.SERVICE}/View", proto { message(9, seasonId) })!!
        val play = router.prepareMoss("${Playerunite.SERVICE}/PlayViewUnite", proto { message(1) { varint(3, 80) }; message(4, seasonId) })!!
        val replies = CopyOnWriteArrayList<ByteArray?>()

        val first = thread { replies += page.recover(-404) }
        assertTrue(arrived.await(5, TimeUnit.SECONDS))
        val second = thread { replies += play.recover(-404) }
        // It has the request of the other to wait for.
        while (second.state != Thread.State.WAITING && second.isAlive) Thread.sleep(1)
        release.countDown()
        listOf(first, second).forEach { it.join(5_000) }

        assertEquals(listOf("season", "playurl"), asked.toList())
        assertEquals(2, replies.filterNotNull().size)
        assertTrue(log.errors.toString(), log.errors.isEmpty())

        page.recover(-404)
        assertEquals("a later page asks anew", 2, asked.count { it == "season" })
    }

    @Test
    fun anInterruptedWaitLeavesTheFeatureOn() {
        val arrived = CountDownLatch(1)
        val release = CountDownLatch(1)
        RegionUnlock.servers = object : RegionServers {
            override fun ask(calls: List<RegionCall>, timeoutMs: Long, first: Region?, all: Boolean, usable: (Region, RegionReply) -> Boolean): Map<Region, RegionReply> {
                arrived.countDown()
                assertTrue(release.await(5, TimeUnit.SECONDS))
                return mapOf(Region.TH to RegionReply.of(200, resourceText("region/season-th.json")))
            }
        }
        val router = router(Region.TH)
        val page = router.prepareMoss("${Viewunite.SERVICE}/View", proto { message(9, proto { string(1, "season_id"); string(2, "37976") }) })!!
        val replies = CopyOnWriteArrayList<Pair<ByteArray?, Boolean>>()

        val owner = thread { page.recover(-404) }
        assertTrue(arrived.await(5, TimeUnit.SECONDS))
        val waiting = thread { replies += page.recover(-404) to Thread.currentThread().isInterrupted }
        while (waiting.state != Thread.State.WAITING && waiting.isAlive) Thread.sleep(1)
        waiting.interrupt()
        waiting.join(5_000)
        release.countDown()
        owner.join(5_000)

        assertEquals("the refusal stands, and the host still sees the interrupt", listOf<Pair<ByteArray?, Boolean>>(null to true), replies.toList())
        assertTrue(router.live(Features.REGION_UNLOCK))
        assertTrue(log.errors.toString(), log.errors.isEmpty())
    }

    @Test
    fun anInterruptedCallerLeavesTheRequestToTheOthers() {
        val arrived = CountDownLatch(1)
        val release = CountDownLatch(1)
        val asked = AtomicInteger()
        RegionUnlock.servers = object : RegionServers {
            override fun ask(calls: List<RegionCall>, timeoutMs: Long, first: Region?, all: Boolean, usable: (Region, RegionReply) -> Boolean): Map<Region, RegionReply> {
                asked.incrementAndGet()
                arrived.countDown()
                return try {
                    assertTrue(release.await(5, TimeUnit.SECONDS))
                    mapOf(Region.TH to RegionReply.of(200, resourceText("region/season-th.json")))
                } catch (_: InterruptedException) {
                    mapOf(Region.TH to RegionReply.Refused("请求超时"))
                }
            }
        }
        router(Region.TH)
        val found = ConcurrentHashMap<String, Boolean>()

        val first = thread { found["interrupted"] = RegionSeason.ask(37976, 0) != null }
        assertTrue(arrived.await(5, TimeUnit.SECONDS))
        val second = thread { found["other"] = RegionSeason.ask(37976, 0) != null }
        while (second.state != Thread.State.WAITING && second.isAlive) Thread.sleep(1)
        first.interrupt()
        first.join(5_000)
        release.countDown()
        second.join(5_000)

        assertEquals(mapOf("interrupted" to false, "other" to true), found.toMap())
        assertEquals(1, asked.get())
    }

    @Test
    fun aNewServerIsAskedWhileTheOldOneHasNotAnswered() {
        val arrived = CountDownLatch(1)
        val release = CountDownLatch(1)
        RegionUnlock.servers = object : RegionServers {
            override fun ask(calls: List<RegionCall>, timeoutMs: Long, first: Region?, all: Boolean, usable: (Region, RegionReply) -> Boolean): Map<Region, RegionReply> {
                val server = calls.single().server
                if (server == "https://th.example.com") {
                    arrived.countDown()
                    release.await(5, TimeUnit.SECONDS)
                }
                val season = JSONObject(resourceText("region/season-th.json")).getJSONObject("result").put("title", server)
                return mapOf(Region.TH to RegionReply.Ok(season))
            }
        }
        router(Region.TH)
        val old = thread { RegionSeason.ask(37976, 0) }
        assertTrue(arrived.await(5, TimeUnit.SECONDS))

        router(strings = mapOf(Region.TH.server.key to "new.example.com"))
        val found = RegionSeason.ask(37976, 0)
        release.countDown()
        old.join(5_000)

        assertEquals("https://new.example.com", found?.json?.getString("title"))
    }
}
