package io.github.bilienhancer.core

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.FutureTask
import kotlin.concurrent.thread
import org.json.JSONObject

/** The ids the app knows an episode by. Its later calls about the episode carry [cid]. [seasonId] is 0 when unknown. */
internal class EpisodeIds(val id: Long, val seasonId: Long, val aid: Long, val cid: Long) {
    companion object {
        /** With a [StandInId] for both unless [aid] and [cid] are both known. */
        fun of(id: Long, seasonId: Long, aid: Long, cid: Long): EpisodeIds =
            if (aid > 0 && cid > 0) EpisodeIds(id, seasonId, aid, cid) else StandInId.of(id).let { EpisodeIds(id, seasonId, it, it) }
    }
}

/** A season as the Southeast Asia server describes it, with at least one episode. */
internal class RegionSeason private constructor(val json: JSONObject, val sections: List<JSONObject>) {
    val id = json.optLong("season_id")
    val main = sections.firstOrNull { it.optString("style") == "positive" } ?: sections.first()

    /** Parse servers may put one video's `aid` on every episode, as a place for comments. */
    private val borrowed = sections.flatMap(::episodesOf).distinctBy { it.optLong("id") }
        .groupBy { it.optLong("aid") }.filterValues { it.size > 1 }.keys

    /** The episode with the video [aid] or [cid], else the first one. */
    fun episodeOf(aid: Long, cid: Long): EpisodeIds {
        val all = sections.flatMap(::episodesOf)
        val named = all.firstOrNull { aid > 0 && aid !in borrowed && it.optLong("aid") == aid } ?: all.firstOrNull { cid > 0 && it.optLong("cid") == cid }
        return idsOf(named ?: episodesOf(main).first())
    }

    fun idsOf(episode: JSONObject): EpisodeIds =
        EpisodeIds.of(episode.optLong("id"), id, episode.optLong("aid").takeIf { it !in borrowed } ?: 0, episode.optLong("cid"))

    companion object {
        private const val PATH = "/intl/gateway/v2/ogv/view/app/season"

        /** A server may look for more subtitles before it answers, and gives that up after 20 s. */
        private const val TIMEOUT_MS = 25_000L

        /**
         * The page and the player ask for a season at the same time, so they share one request. It has a thread of its own,
         * so that a caller who is interrupted gives up for itself alone.
         */
        private val running = ConcurrentHashMap<RegionCall, FutureTask<RegionSeason?>>()

        /** Asks the Southeast Asia server for a season by its own id, one of its episodes', or both. */
        fun ask(seasonId: Long, episodeId: Long): RegionSeason? {
            val ids = mapOf("season_id" to seasonId, "ep_id" to episodeId).filterValues { it > 0 }.mapValues { it.value.toString() }
            if (ids.isEmpty()) return null
            val server = RegionUnlock.configured()[Region.TH] ?: return null
            val client = RegionUnlock.servers ?: return null
            val call = RegionCall(Region.TH, server, PATH, ids + ("s_locale" to "zh_SG") + RegionUnlock.clientParams(Region.TH))
            val task = running.computeIfAbsent(call) {
                FutureTask {
                    try {
                        fetch(client, call)
                    } finally {
                        running.remove(call)
                    }
                }.also { thread(isDaemon = true, name = "BiliEnhancer-season") { it.run() } }
            }
            return try {
                task.get()
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                null
            }
        }

        private fun fetch(client: RegionServers, call: RegionCall): RegionSeason? =
            client.ask(listOf(call), TIMEOUT_MS) { _, reply -> of(reply) != null }[Region.TH]?.let(::of)

        private fun of(reply: RegionReply): RegionSeason? {
            val json = (reply as? RegionReply.Ok)?.body ?: return null
            val sections = json.optJSONArray("modules").objects().filter { episodesOf(it).isNotEmpty() }
            return if (json.optLong("season_id") > 0 && sections.isNotEmpty()) RegionSeason(json, sections) else null
        }

        fun episodesOf(section: JSONObject): List<JSONObject> =
            section.optJSONObject("data")?.optJSONArray("episodes").objects().filter { it.optLong("id") > 0 }
    }
}
