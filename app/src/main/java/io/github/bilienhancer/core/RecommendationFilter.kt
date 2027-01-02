package io.github.bilienhancer.core

/** The two surfaces use the same units, but own separate settings. */
internal class RecommendationSettings(key: String) {
    val duration = TextSetting(
        "${key}_duration", "视频时长（秒）",
        "填 60 保留至少 60 秒的视频，填 60-600 保留 1 至 10 分钟，填 0-600 最长 10 分钟。留空不限。",
        ::normalizeRange,
        listOf(
            ChoiceOption("", "不限"), ChoiceOption("30", "至少 30 秒"), ChoiceOption("60", "至少 1 分钟"),
            ChoiceOption("180", "至少 3 分钟"), ChoiceOption("60-600", "1 至 10 分钟"), ChoiceOption("0-1800", "最多 30 分钟"),
        ),
        input = TextSetting.Input.RANGE,
    )
    val level = IntSetting("${key}_level", "UP 主最低等级", 0..6, 0) { if (it == 0) "不限" else "Lv$it" }
    val views = TextSetting(
        "${key}_views", "播放量（次）",
        "填 1000 保留至少 1000 次播放的视频，填 1000-50000 限定范围，填 0-50000 最多 5 万次。留空不限。",
        ::normalizeRange,
        listOf(
            ChoiceOption("", "不限"), ChoiceOption("1000", "至少 1000 次"), ChoiceOption("10000", "至少 1 万次"),
            ChoiceOption("100000", "至少 10 万次"), ChoiceOption("1000000", "至少 100 万次"),
        ),
        input = TextSetting.Input.RANGE,
    )
    val days = TextSetting(
        "${key}_days", "发布时间（最近几天）", "填正整数，如 7 表示只保留最近 7 天发布的视频。留空不限。",
        { it.trim().toIntOrNull()?.takeIf { days -> days > 0 }?.toString() },
        listOf(ChoiceOption("", "不限")) + listOf(1, 3, 7, 30, 90, 180, 365).map { ChoiceOption("$it", "最近 $it 天") },
        input = TextSetting.Input.NUMBER,
    )

    fun filter(): RecommendationFilter? {
        val seconds = range(duration.value)
        val plays = range(views.value)
        val minLevel = level.value
        val maxDays = days.value.toIntOrNull()
        if (seconds == null && plays == null && minLevel == 0 && maxDays == null) return null
        return RecommendationFilter(seconds, plays, minLevel, maxDays)
    }

    private fun range(text: String): LongRange? {
        val low = text.substringBefore('-').trim().toLongOrNull() ?: return null
        val high = if ('-' in text) text.substringAfter('-').trim().toLongOrNull() ?: return null else Long.MAX_VALUE
        return (low..high).takeIf { low >= 0 && high >= low }
    }

    private fun normalizeRange(text: String): String? = range(text)?.let {
        when {
            it.last != Long.MAX_VALUE -> "${it.first}-${it.last}"
            it.first == 0L -> ""
            else -> it.first.toString()
        }
    }
}

internal const val RECOMMENDATION_SUMMARY = "只保留符合全部条件的视频。等级和发布时间需向 B 站查询，缺失的条件会跳过"

internal data class RecommendedVideo(val aid: Long?, val duration: Long?, val views: Long?, val mid: Long? = null)
internal data class OriginalVideoCard(val title: String, val cover: String)
internal data class RecommendationDetails(val level: Int?, val published: Long?, val original: OriginalVideoCard? = null)

/** Account IDs and video IDs may have the same numeric value. Each endpoint has its own cache keys. */
internal sealed interface RecommendationQuery {
    data class Video(val aid: Long) : RecommendationQuery
    data class Uploader(val mid: Long) : RecommendationQuery
    data class Detail(val aid: Long) : RecommendationQuery
}

/** Supplied by the host process. One lookup per reply, even when it has several lists. */
internal object RecommendationHost {
    @Volatile var lookup: (Set<RecommendationQuery>, firstPage: Boolean) -> Map<RecommendationQuery, RecommendationDetails> =
        { _, _ -> emptyMap() }
}

internal data class RecommendationFilter(
    private val seconds: LongRange?,
    private val plays: LongRange?,
    private val minLevel: Int,
    private val maxDays: Int?,
) {
    val needsDetails get() = minLevel > 0 || maxDays != null

    private fun query(video: RecommendedVideo): RecommendationQuery? {
        val mid = video.mid?.takeIf { it > 0 }
        val aid = video.aid?.takeIf { it > 0 }
        return when {
            minLevel > 0 && mid != null && (maxDays == null || aid == null) -> RecommendationQuery.Uploader(mid)
            aid == null -> null
            minLevel > 0 -> RecommendationQuery.Detail(aid)
            maxDays != null -> RecommendationQuery.Video(aid)
            else -> null
        }
    }

    fun <T> blocked(videos: Map<T, RecommendedVideo>, now: Long = System.currentTimeMillis() / 1000, firstPage: Boolean = false): Set<T> {
        val since = maxDays?.let { now - it * 86400L }
        val blocked = HashSet<T>()
        val pending = linkedMapOf<T, RecommendationQuery>()
        for ((card, video) in videos) {
            if (seconds != null && video.duration != null && video.duration !in seconds ||
                plays != null && video.views != null && video.views !in plays
            ) {
                blocked.add(card)
            } else if (needsDetails) {
                query(video)?.let { pending[card] = it }
            }
        }
        if (pending.isEmpty()) return blocked
        val details = RecommendationHost.lookup(pending.values.toSet(), firstPage)
        for ((card, key) in pending) {
            val info = details[key] ?: continue
            if (info.level != null && info.level < minLevel ||
                since != null && info.published != null && info.published < since
            ) blocked.add(card)
        }
        return blocked
    }
}

private val viewText = Regex("""([0-9]+(?:\.[0-9]+)?)\s*([万萬亿億KkMmBbWw]?)\+?(?:次?播放)?""")

/** Homepage covers often carry only a rounded display string. Never read danmaku or watch time as views. */
internal fun displayedViews(text: String?): Long? {
    val (digits, unit) = viewText.matchEntire(text?.trim() ?: return null)?.destructured ?: return null
    val factor = when (unit) {
        "万", "萬", "W", "w" -> 10_000L
        "亿", "億" -> 100_000_000L
        "K", "k" -> 1_000L
        "M", "m" -> 1_000_000L
        "B", "b" -> 1_000_000_000L
        else -> return digits.toLongOrNull()
    }
    val value = (digits.toBigDecimalOrNull() ?: return null) * factor.toBigDecimal()
    return value.takeIf { it <= Long.MAX_VALUE.toBigDecimal() }?.toLong()
}

internal fun displayedDuration(text: String?): Long? =
    text?.takeIf { ':' in it }?.let(Timecode::parse)?.toLong()?.takeIf { it > 0 }
