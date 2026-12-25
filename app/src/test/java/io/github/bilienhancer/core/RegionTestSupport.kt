package io.github.bilienhancer.core

import org.junit.After

/** Answers each region with [replies], refused when it has none, and keeps what was asked. */
internal class FakeServers(private val replies: Map<Region, RegionReply>) : RegionServers {
    class Asked(val calls: List<RegionCall>, val first: Region?, val usable: (Region, RegionReply) -> Boolean) {
        val regions get() = calls.mapTo(LinkedHashSet()) { it.region }
        val path get() = calls.map { it.path }.distinct().single()
        val params get() = calls.map { it.params }.distinct().single()
    }

    val asked = ArrayList<Asked>()

    override fun ask(calls: List<RegionCall>, timeoutMs: Long, first: Region?, all: Boolean, usable: (Region, RegionReply) -> Boolean): Map<Region, RegionReply> {
        asked += Asked(calls, first, usable)
        return calls.associate { it.region to (replies[it.region] ?: RegionReply.Refused("请求超时")) }
    }
}

/** Has [RegionUnlock] drop every episode it knows, by giving it as many others as it keeps. */
internal fun forgetEpisodes() {
    for (id in 1L..200L) RegionUnlock.remember(-id, Unlocked(Region.HK, -id, seasonId = 0))
    RegionUnlock.list((1L..5000L).map { EpisodeIds(-it, seasonId = 0, aid = 0, cid = -it) })
}

abstract class RegionTest : PlayeruniteTest() {
    protected val log = RecordingLogger()

    @After
    fun reset() {
        RegionUnlock.servers = null
        forgetEpisodes()
        RegionUnlock.build = null
        Config(Features.all).reload(flags())
    }

    /** A router with only this feature on and a server set for each of [servers]. */
    internal fun router(
        vararg servers: Region,
        booleans: Map<String, Boolean> = emptyMap(),
        ints: Map<String, Int> = emptyMap(),
        strings: Map<String, String> = emptyMap(),
    ): Router {
        val config = Config(Features.all)
        val router = Router(Features.all, config, log)
        config.reload(
            flags(
                booleans = mapOf(Features.REGION_UNLOCK to true) + booleans,
                ints = ints,
                strings = servers.associate { it.server.key to "${it.id}.example.com" } + strings,
            ),
        )
        return router
    }

    internal fun serve(vararg replies: Pair<Region, RegionReply>): FakeServers =
        FakeServers(replies.toMap()).also { RegionUnlock.servers = it }
}
