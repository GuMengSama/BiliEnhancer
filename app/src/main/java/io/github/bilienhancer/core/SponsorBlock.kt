package io.github.bilienhancer.core

import java.security.MessageDigest
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

/**
 * A community-marked segment of one video page, in player milliseconds: [start] inclusive, [end] exclusive.
 * [uuids] lists the underlying server UUIDs (for view reporting), and [videoDurationMs] records the video duration
 * at submission time (0 when absent) to guard against stale timestamps after a re-upload.
 */
data class Segment(
    val start: Int,
    val end: Int,
    val category: SegmentCategory,
    val uuids: List<String> = emptyList(),
    val videoDurationMs: Int = 0,
) {
    init {
        require(start in 0 until end) { "segment $start..$end" }
    }
}

/** A point-in-time highlight (`poi_highlight`, action `poi`) at [timeMs]. */
data class Highlight(
    val timeMs: Int,
    val uuid: String = "",
    val videoDurationMs: Int = 0,
) {
    init {
        require(timeMs >= 0) { "highlight $timeMs" }
    }
}

/** Unfiltered segment entry from the server, preserving vote counts, locks and all action types for list/vote/dedup UI. */
data class RawSegment(
    val startSec: Double,
    val endSec: Double,
    val cid: String,
    val uuid: String,
    val category: String,
    val actionType: String,
    val videoDurationSec: Double,
    val locked: Int,
    val votes: Int,
)

/** What the community marked on one video page: the unmerged [segments], the [full] label, and any [highlights]. */
data class Marks(
    val segments: List<Segment>,
    val full: FullLabel?,
    val highlights: List<Highlight> = emptyList(),
) {
    companion object {
        val NONE = Marks(emptyList(), null, emptyList())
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
 * The BilibiliSponsorBlock community database. Only the first four hex digits of the video's hash leave the device on reads.
 * [SERVERS] is the community server list (github.com/BilibiliSponsorBlock/server_list, data/servers.json, 2026-12-07)
 * in file order: the primary servers first, then the mirrors.
 */
object SponsorBlock {
    const val PRIMARY_HINT = "https://bsb.prts.cc"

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

    const val ACTION_SKIP = "skip"
    const val ACTION_MUTE = "mute"
    const val ACTION_FULL = "full"
    const val ACTION_POI = "poi"

    /** Segments whose recorded video duration differs from the playing video by more than this are ignored. */
    const val DURATION_TOLERANCE_MS = 2_000

    private const val MAX_SECONDS = Int.MAX_VALUE / 1000
    private val HEX_DIGITS = "0123456789abcdef".toCharArray()

    fun url(server: String, bvid: String): String = "$server/api/skipSegments/${sha256Hex(bvid).take(4)}"

    /** True when [recordedDurationMs] is absent (<= 0), [actualDurationMs] is unknown (<= 0), or they agree within [DURATION_TOLERANCE_MS]. */
    fun matchesDuration(recordedDurationMs: Int, actualDurationMs: Int): Boolean {
        if (recordedDurationMs <= 0 || actualDurationMs <= 0) return true
        return abs(recordedDurationMs.toLong() - actualDurationMs.toLong()) <= DURATION_TOLERANCE_MS
    }

    /**
     * Parses marks for [page] from a hash-prefix reply, keeping individual segments unmerged so duration filtering
     * happens before merging (preventing a stale segment from poisoning an overlapping valid one).
     * Throws when [json] is not a JSON array.
     */
    fun parse(json: String, bvid: String, page: VideoPage): Marks = parse(JSONArray(json), bvid, page)

    internal fun pageReply(code: Int, bvid: String, page: VideoPage, body: () -> String): Reply =
        Reply.of(code, { videos, _ ->
            val matching = JSONArray()
            for (v in 0 until videos.length()) {
                val video = videos.optJSONObject(v) ?: continue
                if (video.optString("videoID") == bvid) matching.put(video)
            }
            when {
                matching.length() == 0 -> Reply.Empty
                parse(matching, bvid, page) != Marks.NONE -> Reply.Found(matching.toString())
                else -> Reply.NoMatch(matching.toString())
            }
        }, body)

    private fun parse(videos: JSONArray, bvid: String, page: VideoPage): Marks {
        val found = ArrayList<Segment>()
        val highlights = ArrayList<Highlight>()
        val fulls = HashSet<FullLabel>()
        val targetCid = page.cid.toString()
        for (v in 0 until videos.length()) {
            val video = videos.optJSONObject(v) ?: continue
            if (video.optString("videoID") != bvid) continue
            val entries = video.optJSONArray("segments") ?: continue
            for (e in 0 until entries.length()) {
                val entry = entries.optJSONObject(e) ?: continue
                val entryCid = entry.optString("cid")
                if (entryCid.isNotEmpty() && entryCid != targetCid) continue
                when (entry.optString("actionType", ACTION_SKIP)) {
                    ACTION_FULL -> FullLabel.of(entry.optString("category"))?.let(fulls::add)
                    ACTION_POI -> highlightOf(entry)?.let(highlights::add)
                    else -> segmentOf(entry)?.let(found::add)
                }
            }
        }
        return Marks(
            segments = found.sortedBy { it.start },
            full = FullLabel.entries.firstOrNull { it in fulls },
            highlights = highlights.sortedBy { it.timeMs },
        )
    }

    /**
     * Parses every raw segment of [bvid] (all categories and action types) from a hash-prefix reply, optionally
     * filtered to [cid] (blank [cid] keeps all). Used for the segment list dialog and duplicate detection.
     */
    fun parseAll(json: String, bvid: String, cid: String = ""): List<RawSegment> {
        val videos = JSONArray(json)
        val out = ArrayList<RawSegment>()
        for (v in 0 until videos.length()) {
            val video = videos.optJSONObject(v) ?: continue
            if (video.optString("videoID") != bvid) continue
            val entries = video.optJSONArray("segments") ?: continue
            for (e in 0 until entries.length()) {
                val entry = entries.optJSONObject(e) ?: continue
                val entryCid = entry.optString("cid")
                if (cid.isNotEmpty() && entryCid.isNotEmpty() && entryCid != cid) continue
                rawSegmentOf(entry)?.let(out::add)
            }
        }
        return out.sortedBy { it.startSec }
    }

    private fun segmentOf(entry: JSONObject): Segment? {
        val category = SegmentCategory.of(entry.optString("category")) ?: return null
        val action = entry.optString("actionType", ACTION_SKIP)
        val accepted = when {
            action == ACTION_SKIP && category != SegmentCategory.POI_HIGHLIGHT -> true
            action == ACTION_MUTE && category == SegmentCategory.JUMPSCARE -> true
            else -> false
        }
        if (!accepted) return null
        val span = entry.optJSONArray("segment") ?: return null
        val from = span.optDouble(0)
        val to = span.optDouble(1)
        if (!(from >= 0 && to > from && to <= MAX_SECONDS)) return null
        val start = Math.round(from * 1000).toInt()
        val end = Math.round(to * 1000).toInt()
        if (end <= start) return null
        val uuid = entry.optString("UUID").trim()
        val durMs = durationMsOf(entry)
        return Segment(start, end, category, if (uuid.isNotEmpty()) listOf(uuid) else emptyList(), durMs)
    }

    private fun highlightOf(entry: JSONObject): Highlight? {
        if (entry.optString("category") != SegmentCategory.POI_HIGHLIGHT.key) return null
        val span = entry.optJSONArray("segment") ?: return null
        val time = span.optDouble(0)
        if (!(time >= 0 && time <= MAX_SECONDS)) return null
        val timeMs = Math.round(time * 1000).toInt()
        val uuid = entry.optString("UUID").trim()
        return Highlight(timeMs, uuid, durationMsOf(entry))
    }

    private fun rawSegmentOf(entry: JSONObject): RawSegment? {
        val span = entry.optJSONArray("segment") ?: return null
        if (span.length() < 2) return null
        val start = span.optDouble(0, Double.NaN)
        val end = span.optDouble(1, Double.NaN)
        if (!start.isFinite() || !end.isFinite() || start < 0 || end < start) return null
        val dur = entry.optDouble("videoDuration", 0.0).takeIf { it.isFinite() && it > 0 } ?: 0.0
        return RawSegment(
            startSec = start,
            endSec = end,
            cid = entry.optString("cid"),
            uuid = entry.optString("UUID"),
            category = entry.optString("category"),
            actionType = entry.optString("actionType", ACTION_SKIP),
            videoDurationSec = dur,
            locked = entry.optInt("locked", 0),
            votes = entry.optInt("votes", 0),
        )
    }

    private fun durationMsOf(entry: JSONObject): Int {
        val dur = entry.optDouble("videoDuration", 0.0)
        if (!dur.isFinite() || dur <= 0 || dur > MAX_SECONDS) return 0
        return Math.round(dur * 1000).toInt()
    }

    internal fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        val out = CharArray(digest.size * 2)
        for (i in digest.indices) {
            val value = digest[i].toInt() and 0xFF
            out[i * 2] = HEX_DIGITS[value ushr 4]
            out[i * 2 + 1] = HEX_DIGITS[value and 0x0F]
        }
        return String(out)
    }
}

/**
 * [segments] sorted by start, with overlapping and touching ones joined across categories. A joined segment keeps the
 * category of the one that starts first, and combines all underlying UUIDs.
 */
fun mergeSegments(segments: List<Segment>): List<Segment> {
    val out = ArrayList<Segment>()
    for (next in segments.sortedBy { it.start }) {
        val last = out.lastOrNull()
        if (last != null && next.start <= last.end) {
            out[out.lastIndex] = Segment(
                start = last.start,
                end = maxOf(last.end, next.end),
                category = last.category,
                uuids = (last.uuids + next.uuids).distinct(),
                videoDurationMs = if (last.videoDurationMs > 0) last.videoDurationMs else next.videoDurationMs,
            )
        } else {
            out.add(next)
        }
    }
    return out
}

/** Merges overlapping/touching segments only within the same category (for progress bar rendering). */
fun mergeByCategory(segments: List<Segment>): List<Segment> =
    segments.groupBy { it.category }.values.flatMap(::mergeSegments).sortedBy { it.start }
