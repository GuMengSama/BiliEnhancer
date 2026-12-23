package io.github.bilienhancer.core

import java.util.EnumMap
import java.util.Locale
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.json.JSONArray
import org.json.JSONObject

/**
 * A mirror's stream URL: scheme, host, and the path and query that every mirror of the same storage takes. P2P nodes
 * (an IP address, a port, `/v1/resource/`) take other ones, so their URLs do not match.
 */
private val MIRROR_URL =
    Regex("""(https?://)((?:upos|cn)-[a-z0-9-]+\.(?:bilivideo\.com|akamaized\.net))(/(?:upgcxcode|iupxcodeboss)/.*)""")

private fun hostOf(url: String): String? = MIRROR_URL.matchEntire(url)?.run { groupValues[2] }

/**
 * The hosts to pick from and to test. They served all three storage origins (`og`) on 2026-12-23, and
 * `ali`, `cos`, `cosb` and `hwb` also Southeast Asia's. Of the app's other hosts, `hw`, `hwo1`, `08c` and `08h` redirected to P2P
 * nodes. `cosov` is for people outside the mainland.
 */
internal val CDN_NODES = listOf(
    mirror("ali", "阿里云"),
    mirror("alib", "阿里云"),
    mirror("alio1", "阿里云"),
    mirror("cos", "腾讯云"),
    mirror("cosb", "腾讯云"),
    mirror("coso1", "腾讯云"),
    mirror("hwb", "华为云"),
    mirror("08ct", "华为云"),
    mirror("bd", "百度云"),
    mirror("bos", "百度云"),
    mirror("cosov", "腾讯云海外"),
)

private fun mirror(id: String, cloud: String) = ChoiceOption("upos-sz-mirror$id.bilivideo.com", "$cloud（$id）")

/** What a region's CDN is picked from. */
internal val CDN_CHOICES = listOf(ChoiceOption("", "不指定")) + CDN_NODES

/** The URLs of one stream, its base URL first. */
internal class StreamUrls(private val stream: JSONObject) {
    private val backups = stream.optJSONArray("backup_url")
    private val all = (listOf(stream.opt("base_url")) + (0 until (backups?.length() ?: 0)).map { backups?.opt(it) })
        .filterIsInstance<String>().filter { it.isNotBlank() }

    /** The mirrors the server named. Without any, [on] can name none. */
    val hosts: List<String> = all.mapNotNull(::hostOf)

    /** The same file on [host], or null when the server gave P2P nodes only. */
    fun on(host: String): String? {
        all.firstOrNull { hostOf(it) == host }?.let { return it }
        // An Akamai URL carries a token of its own, which other mirrors may not take.
        val mirror = all.filter { hostOf(it) != null }.minByOrNull { ".akamaized.net/" in it } ?: return null
        val (scheme, _, file) = checkNotNull(MIRROR_URL.matchEntire(mirror)).destructured
        return "$scheme$host$file"
    }

    /** Makes [host] the first to be asked. The player goes on to the others when it fails. */
    fun prefer(host: String) {
        val url = on(host) ?: return
        stream.put("base_url", url)
        stream.put("backup_url", JSONArray(all.filter { it != url }))
    }
}

interface CdnProbe {
    /**
     * The one of [urls] whose first [bytes] arrive first, or null when none has delivered them after [timeoutMs].
     * Blocks until then. Never throws.
     */
    fun fastest(urls: List<String>, bytes: Int, timeoutMs: Long): String?
}

/** Which mirror is the fastest for each region, measured with the streams that are played. [now] is in nanoseconds. */
internal class CdnNodes(private val probe: CdnProbe, private val now: () -> Long = System::nanoTime) {
    private inner class Measurement(stream: StreamUrls) {
        private val startedAt = now()
        private val task = FutureTask {
            val hosts = (stream.hosts + CDN_NODES.map { it.key }).distinct().associateBy { stream.on(it) }
            hosts[probe.fastest(hosts.keys.filterNotNull(), SAMPLE_BYTES, MEASURE_MS)]
        }

        init {
            Thread(task, "BiliEnhancer-cdn").apply { isDaemon = true }.start()
        }

        val usable get() = !task.isDone || task.get() != null && now() - startedAt < TimeUnit.MINUTES.toNanos(LIFETIME_MIN)

        fun await(deadline: Long): String? = try {
            task.get(deadline - now(), TimeUnit.NANOSECONDS)
        } catch (_: TimeoutException) {
            null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }
    }

    private val measurements = EnumMap<Region, Measurement>(Region::class.java)

    /** The host to fetch [stream] from, or null when none is known within [WAIT_MS]. The measurement then goes on for the next playback. */
    fun fastest(region: Region, stream: StreamUrls): String? {
        val deadline = now() + TimeUnit.MILLISECONDS.toNanos(WAIT_MS)
        val known = synchronized(measurements) { measurements[region]?.takeIf { it.usable } }
        if (known != null) {
            val host = known.await(deadline) ?: return null
            // It was the fastest with another stream, and may have gone down since or not hold this one.
            val left = TimeUnit.NANOSECONDS.toMillis(deadline - now())
            if (probe.fastest(listOfNotNull(stream.on(host)), CHECK_BYTES, left) != null) return host
        }
        val fresh = synchronized(measurements) {
            measurements[region]?.takeIf { it !== known && it.usable } ?: Measurement(stream).also { measurements[region] = it }
        }
        return fresh.await(deadline)
    }

    private companion object {
        /**
         * How long playback may wait. A mirror 150 ms away takes 1.2 s for the sample: some four round trips to
         * connect, and four more for TCP to speed up.
         */
        const val WAIT_MS = 1_500L
        const val MEASURE_MS = 8_000L

        /** About two episodes. The network the person is on may have changed by then. */
        const val LIFETIME_MIN = 45L
        const val SAMPLE_BYTES = 256 * 1024
        const val CHECK_BYTES = 16 * 1024
    }
}

/** Points a parse server's streams at the CDN host set for its region, or at the fastest one measured. */
internal object RegionCdn {
    /** Set once by the host runtime before the hooks install. */
    @Volatile var nodes: CdnNodes? = null

    /** Rewrites `base_url` and `backup_url` of each of [streams] in place. */
    fun apply(region: Region, streams: List<JSONObject>) {
        val all = streams.map(::StreamUrls)
        val host = region.cdn.value.ifEmpty {
            if (!regionCdnAuto.value) return
            val sample = all.firstOrNull { it.hosts.isNotEmpty() } ?: return
            nodes?.fastest(region, sample) ?: return
        }
        for (stream in all) stream.prefer(host)
    }
}

/** How fast a CDN node is. [kbps], in KB/s, is null until it is tested, and zero when it did not deliver. */
data class NodeSpeed(val node: ChoiceOption, val kbps: Int? = null) {
    val label: String
        get() = when {
            kbps == null -> "…"
            kbps == 0 -> "失败"
            kbps < 1024 -> "$kbps KB/s"
            else -> String.format(Locale.ROOT, "%.1f MB/s", kbps / 1024.0)
        }
}

/** What a CDN test has found so far. [status] says how far it is, and [speeds] has the fastest node first and the untested ones last. */
data class CdnReport(val status: String, val speeds: List<NodeSpeed>)

/** The best stream of a `x/player/playurl` reply that a mirror serves, or null without one. */
internal fun sampleIn(reply: JSONObject): StreamUrls? {
    val videos = reply.optJSONObject("data")?.optJSONObject("dash")?.optJSONArray("video") ?: return null
    return (0 until videos.length()).mapNotNull(videos::optJSONObject).sortedByDescending { it.optLong("bandwidth") }
        .map(::StreamUrls).firstOrNull { it.hosts.isNotEmpty() }
}
