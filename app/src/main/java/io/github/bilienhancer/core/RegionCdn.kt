package io.github.bilienhancer.core

import java.util.Locale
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

    /** Whether the server named a mirror, so that [on] can name another. */
    val mirrored: Boolean = all.any { hostOf(it) != null }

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

/** Points a parse server's streams at the CDN host set for its region. */
internal object RegionCdn {
    /** Rewrites `base_url` and `backup_url` of each of [streams] in place. */
    fun apply(region: Region, streams: List<JSONObject>) {
        val host = region.cdn.value.ifEmpty { return }
        for (stream in streams) StreamUrls(stream).prefer(host)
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
        .map(::StreamUrls).firstOrNull { it.mirrored }
}
