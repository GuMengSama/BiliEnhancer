package io.github.bilienhancer.core

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/** A community-marked segment of one video page, in player milliseconds: [start] inclusive, [end] exclusive. */
data class Segment(val start: Int, val end: Int, val category: SegmentCategory) {
    init {
        require(start in 0 until end) { "segment $start..$end" }
    }
}

/** What the community marked on one video page: the [segments], and the [full] label of the whole video, if any. */
data class Marks(val segments: List<Segment>, val full: FullLabel?) {
    companion object {
        val NONE = Marks(emptyList(), null)
    }
}

/** What the player plays: the aid and cid of the page, as the player's display params give them. */
data class VideoPage(val aid: Long, val cid: Long)

/** The public av to BV mapping: aid xor a fixed key, base 58, with two pairs of digits swapped. */
object Bvid {
    private const val ALPHABET = "FcwAPNKTMug3GV5Lj7EJnHpWsx4tb8haYeviqBz6rkCy12mUSDQX9RdoZf"
    private const val XOR = 23442827791579L
    private const val MAX_AID = 1L shl 51

    /** The aids that have a BV id. */
    val AIDS: LongRange = 1 until MAX_AID

    fun of(aid: Long): String {
        require(aid in AIDS) { "aid $aid" }
        val digits = "BV1000000000".toCharArray()
        var rest = (MAX_AID or aid) xor XOR
        var at = digits.lastIndex
        while (rest > 0) {
            digits[at--] = ALPHABET[(rest % 58).toInt()]
            rest /= 58
        }
        digits[3] = digits[9].also { digits[9] = digits[3] }
        digits[4] = digits[7].also { digits[7] = digits[4] }
        return String(digits)
    }
}

/**
 * The BilibiliSponsorBlock community database. Only the first four hex digits of the video's hash leave the device.
 * [SERVERS] is the community server list (github.com/BilibiliSponsorBlock/server_list, data/servers.json, 2026-12-07)
 * in file order: the primary servers first, then the mirrors.
 */
object SponsorBlock {
    val SERVERS: List<String> = listOf(
        "https://bsb.prts.cc",
        "https://bsb.mugendaimewtype.com",
        "https://120-25-171-215.sslip.io",
        "https://bsb.958008.xyz",
        "https://bsb.nekoha149.dpdns.org",
        "https://bsbvc.nekoha149.dpdns.org",
        "https://bsb.yqu.moe",
        "https://bsb.9612306.xyz",
        "https://eo.bsb.9612306.xyz",
        "https://bsb.nkbe.top",
        "https://bsb.moemc.eu.org",
        "https://bili.vps-hz2-ali.wzjer.com",
        "https://bsb.0doo.dev",
    )

    private const val SKIP = "skip"
    private const val FULL = "full"
    private const val MAX_SECONDS = Int.MAX_VALUE / 1000

    fun url(server: String, bvid: String): String = "$server/api/skipSegments/${sha256Hex(bvid).take(4)}"

    /**
     * The marks of [page] in the reply for its hash prefix, which lists every video of that prefix: those of [bvid] and
     * the page's cid. The segments are the entries of a [SegmentCategory] and action `skip`, sorted by start, with
     * overlapping and touching ones of the same category merged. The full label is the first [FullLabel] of the
     * registry among the entries of action `full`. Throws when [json] is not a JSON array.
     */
    fun parse(json: String, bvid: String, page: VideoPage): Marks {
        val videos = JSONArray(json)
        val found = ArrayList<Segment>()
        val fulls = HashSet<FullLabel>()
        for (v in 0 until videos.length()) {
            val video = videos.optJSONObject(v) ?: continue
            if (video.optString("videoID") != bvid) continue
            val entries = video.optJSONArray("segments") ?: continue
            for (e in 0 until entries.length()) {
                val entry = entries.optJSONObject(e) ?: continue
                if (entry.optString("cid") != page.cid.toString()) continue
                if (entry.optString("actionType") == FULL) FullLabel.of(entry.optString("category"))?.let(fulls::add)
                else segmentOf(entry)?.let(found::add)
            }
        }
        val segments = found.groupBy { it.category }.values.flatMap(::mergeSegments).sortedBy { it.start }
        return Marks(segments, FullLabel.entries.firstOrNull { it in fulls })
    }

    private fun segmentOf(entry: JSONObject): Segment? {
        val category = SegmentCategory.of(entry.optString("category")) ?: return null
        if (entry.optString("actionType") != SKIP) return null
        val span = entry.optJSONArray("segment") ?: return null
        val from = span.optDouble(0)
        val to = span.optDouble(1)
        if (!(from >= 0 && to > from && to <= MAX_SECONDS)) return null
        val start = Math.round(from * 1000).toInt()
        val end = Math.round(to * 1000).toInt()
        return if (end > start) Segment(start, end, category) else null
    }

    private fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}

/**
 * [segments] sorted by start, with overlapping and touching ones joined across categories. A joined segment keeps the
 * category of the one that starts first.
 */
fun mergeSegments(segments: List<Segment>): List<Segment> {
    val out = ArrayList<Segment>()
    for (next in segments.sortedBy { it.start }) {
        val last = out.lastOrNull()
        if (last != null && next.start <= last.end) out[out.lastIndex] = Segment(last.start, maxOf(last.end, next.end), last.category)
        else out.add(next)
    }
    return out
}
