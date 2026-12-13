package io.github.bilienhancer.core

import java.security.SecureRandom
import java.util.Locale
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

/** Metadata for every SponsorBlock category (including `exclusive_access` which is full-video only). */
data class CategorySpec(
    val key: String,
    val label: String,
    val summary: String,
    val color: Int,
    val brightColor: Int,
    val actions: List<String>,
    val minSkipDurationSec: Double = 0.0,
) {
    /** Actions this module lets contributors submit for this category. */
    val submittableActions: List<String>
        get() = if (key == SegmentCategory.JUMPSCARE.key) {
            listOf(SponsorBlock.ACTION_MUTE)
        } else {
            actions.filter { it != SponsorBlock.ACTION_MUTE }
        }
}

/** Validation outcome for a SponsorBlock private user ID. */
enum class UserIdCheck {
    OK,
    BELOW_SERVER_MINIMUM,
    TOO_SHORT,
    INVALID_CHARACTERS,
}

/** Outcome of validating a newly entered private user ID in account UI. */
sealed interface IdChangeCheck {
    data object Unchanged : IdChangeCheck
    data class Rejected(val message: String) : IdChangeCheck
    data class Ready(val newId: String, val warning: String?) : IdChangeCheck
}

/** A segment queued for submission via `POST /api/skipSegments`. */
data class NewSegment(
    val startSec: Double,
    val endSec: Double,
    val category: String,
    val actionType: String,
)

/** Editable draft row inside the submission dialog. */
data class SegmentDraft(
    var category: CategorySpec,
    var action: String,
    var start: String,
    var end: String,
)

/** Result of validating a list of [SegmentDraft] rows before submission. */
data class ValidationResult(
    val segments: List<NewSegment>,
    val error: String?,
)

/** Vote action codes accepted by `POST /api/voteOnSponsorTime`. */
enum class VoteType(val code: Int) {
    UPVOTE(1),
    DOWNVOTE(0),
    UNDO(20),
}

/** Result of any SponsorBlock write API call (submit, vote, setUsername). */
data class WriteResult(
    val success: Boolean,
    val httpCode: Int?,
    val uuid: String?,
    val message: String,
)

/** Result of `GET /api/userInfo`. */
data class SponsorUserInfo(
    val userName: String,
    val segmentCount: Int,
    val viewCount: Long,
    val minutesSaved: Double,
    val vip: Boolean,
    val warnings: Int,
    val warningReason: String,
    val banned: Boolean,
)

/**
 * Pure-JVM contributor protocol logic for BilibiliSponsorBlock:
 * user ID generation/validation/hashing, time formatting/parsing, submission validation,
 * duplicate detection, shared UI copy formatting, and JSON payload codecs.
 */
object SponsorContributor {
    const val MIN_USER_ID_LENGTH = 4
    const val SERVER_MIN_USER_ID_LENGTH = 30
    const val GENERATED_USER_ID_LENGTH = 36
    const val PUBLIC_ID_HASH_TIMES = 5000
    const val MIN_POI_START_SEC = 2.0
    const val MAX_COVERAGE_RATIO = 0.8
    const val DUPLICATE_OVERLAP_RATIO = 0.8

    const val SHORT_ID_WARNING =
        "当前私人 ID 少于 $SERVER_MIN_USER_ID_LENGTH 位：服务器默认配置下会拒绝提交、并静默忽略投票（不报错但不计票）；查看统计和改用户名不受影响。"

    private const val ID_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    private val random = SecureRandom()
    @Volatile private var cachedPublicId: Pair<String, String>? = null

    val categories: List<CategorySpec> = SegmentCategory.entries.map { c ->
        CategorySpec(
            key = c.key,
            label = c.label,
            summary = categorySummary(c),
            color = c.solidColor,
            brightColor = c.color or 0xFF000000.toInt(),
            actions = c.actions,
            minSkipDurationSec = c.minSkipDurationSec,
        )
    } + CategorySpec(
        key = FullLabel.EXCLUSIVE_ACCESS.key,
        label = FullLabel.EXCLUSIVE_ACCESS.label,
        summary = "用于整段视频标签，例如仅限会员或抢先看的内容。",
        color = 0xFF00543A.toInt(),
        brightColor = 0xFF00C48C.toInt(),
        actions = listOf(SponsorBlock.ACTION_FULL),
    )

    val submittableCategories: List<CategorySpec> = categories.filter { it.submittableActions.isNotEmpty() }

    fun categoryOf(key: String): CategorySpec? = categories.firstOrNull { it.key == key }

    /** Categories that accept [actionType] and differ from [currentKey], for vote category changes. */
    fun changeableCategories(currentKey: String, actionType: String): List<CategorySpec> =
        categories.filter { it.key != currentKey && actionType in it.actions }

    fun actionLabel(actionType: String): String = when (actionType) {
        SponsorBlock.ACTION_SKIP -> "跳过"
        SponsorBlock.ACTION_MUTE -> "静音（按跳过处理）"
        SponsorBlock.ACTION_FULL -> "整段标签"
        SponsorBlock.ACTION_POI -> "精彩时刻"
        else -> actionType
    }

    fun generateUserId(): String = buildString(GENERATED_USER_ID_LENGTH) {
        repeat(GENERATED_USER_ID_LENGTH) {
            append(ID_ALPHABET[random.nextInt(ID_ALPHABET.length)])
        }
    }

    fun checkUserId(raw: String): UserIdCheck {
        if (raw.length < MIN_USER_ID_LENGTH) return UserIdCheck.TOO_SHORT
        if (raw.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }) return UserIdCheck.INVALID_CHARACTERS
        if (raw.length < SERVER_MIN_USER_ID_LENGTH) return UserIdCheck.BELOW_SERVER_MINIMUM
        return UserIdCheck.OK
    }

    /** True when [raw] is valid to store in remote preferences (either empty to clear, or passing [checkUserId]). */
    fun isStorableUserId(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return true
        val check = checkUserId(trimmed)
        return check == UserIdCheck.OK || check == UserIdCheck.BELOW_SERVER_MINIMUM
    }

    /** Validates a typed replacement private ID against [currentId] for both host and app account UIs. */
    fun checkNewUserId(currentId: String, typed: String): IdChangeCheck {
        val newId = typed.trim()
        if (newId == currentId) return IdChangeCheck.Unchanged
        return when (checkUserId(newId)) {
            UserIdCheck.TOO_SHORT -> IdChangeCheck.Rejected("私人 ID 至少需要 $MIN_USER_ID_LENGTH 个字符")
            UserIdCheck.INVALID_CHARACTERS -> IdChangeCheck.Rejected("私人 ID 不能包含空格或控制字符")
            UserIdCheck.BELOW_SERVER_MINIMUM -> IdChangeCheck.Ready(newId, SHORT_ID_WARNING)
            UserIdCheck.OK -> IdChangeCheck.Ready(newId, null)
        }
    }

    /** Formats [SponsorUserInfo] into the summary lines shared by host and module-app account dialogs. */
    fun formatUserInfo(user: SponsorUserInfo): String = buildString {
        append("用户名：").append(user.userName.ifBlank { "—" })
        append("\n提交片段：").append(user.segmentCount)
        append("\n被跳过次数：").append(user.viewCount)
        append("\n为大家节省：").append(String.format(Locale.ROOT, "%.1f", user.minutesSaved)).append(" 分钟")
        if (user.vip) append("\n身份：VIP")
        if (user.warnings > 0) append("\n警告：").append(user.warnings).append("（").append(user.warningReason).append("）")
        if (user.banned) append("\n账号已被封禁")
    }

    /** Public ID = 5000 iterative SHA-256 hex hashes of the private ID, matching SponsorBlockServer, cached for last ID. */
    fun publicUserId(privateUserId: String): String {
        cachedPublicId?.let { (cachedPrivate, cachedPublic) ->
            if (cachedPrivate == privateUserId) return cachedPublic
        }
        var value = privateUserId
        repeat(PUBLIC_ID_HASH_TIMES) { value = SponsorBlock.sha256Hex(value) }
        cachedPublicId = privateUserId to value
        return value
    }

    fun formatTime(ms: Long): String {
        val totalTenths = (ms.coerceAtLeast(0L) + 50L) / 100L
        val minutes = totalTenths / 600L
        val seconds = (totalTenths % 600L) / 10.0
        return String.format(Locale.ROOT, "%d:%04.1f", minutes, seconds)
    }

    /** Supports `ss.s`, `m:ss.s`, and `h:mm:ss.s`. */
    fun parseTime(raw: String): Double? {
        val parts = raw.trim().split(':')
        if (parts.isEmpty() || parts.size > 3 || parts.any { it.isBlank() }) return null
        var total = 0.0
        parts.forEachIndexed { index, part ->
            val value = part.trim().toDoubleOrNull() ?: return null
            if (!value.isFinite() || value < 0 || (index > 0 && value >= 60)) return null
            total = total * 60 + value
        }
        return total
    }

    fun validateSubmission(drafts: List<SegmentDraft>, durationSec: Double?): ValidationResult {
        if (drafts.isEmpty()) return ValidationResult(emptyList(), "请至少添加一个片段")
        val segments = ArrayList<NewSegment>(drafts.size)
        drafts.forEachIndexed { index, draft ->
            val label = "片段 ${index + 1}"
            val segment = when (draft.action) {
                SponsorBlock.ACTION_FULL -> NewSegment(0.0, 0.0, draft.category.key, draft.action)
                SponsorBlock.ACTION_POI -> {
                    val time = parseTime(draft.start) ?: return ValidationResult(emptyList(), "$label：时间格式不正确")
                    if (time < MIN_POI_START_SEC) {
                        return ValidationResult(emptyList(), "$label：精彩时刻不能早于 ${MIN_POI_START_SEC.toInt()} 秒")
                    }
                    if (durationSec != null && time > durationSec) {
                        return ValidationResult(emptyList(), "$label：超出视频时长")
                    }
                    NewSegment(time, time, draft.category.key, draft.action)
                }
                else -> {
                    val start = parseTime(draft.start) ?: return ValidationResult(emptyList(), "$label：开始时间格式不正确")
                    val end = parseTime(draft.end) ?: return ValidationResult(emptyList(), "$label：结束时间格式不正确")
                    if (end <= start) return ValidationResult(emptyList(), "$label：结束时间必须晚于开始时间")
                    if (durationSec != null && end > durationSec) return ValidationResult(emptyList(), "$label：超出视频时长")
                    val minimum = draft.category.minSkipDurationSec
                    if (draft.action == SponsorBlock.ACTION_SKIP && end - start < minimum) {
                        return ValidationResult(emptyList(), "$label：${draft.category.label}至少需要 ${minimum.toInt()} 秒")
                    }
                    NewSegment(start, end, draft.category.key, draft.action)
                }
            }
            segments += segment
        }
        if (durationSec != null && durationSec > 0 && coverageSec(segments) > durationSec * MAX_COVERAGE_RATIO) {
            return ValidationResult(emptyList(), "片段合计超过视频时长的 80%，服务器会拒绝")
        }
        return ValidationResult(segments, null)
    }

    /** Merged total length in seconds, excluding `padding`, `full`, and `poi` (matching server `exceedsSubmissionCoverage`). */
    fun coverageSec(segments: List<NewSegment>): Double {
        val ranges = segments
            .filter { it.category != SegmentCategory.PADDING.key && it.endSec > it.startSec }
            .map { it.startSec to it.endSec }
            .sortedBy { it.first }
        var total = 0.0
        var currentStart = Double.NaN
        var currentEnd = Double.NaN
        for ((start, end) in ranges) {
            if (currentStart.isNaN() || start > currentEnd) {
                if (!currentStart.isNaN()) total += currentEnd - currentStart
                currentStart = start
                currentEnd = end
            } else if (end > currentEnd) {
                currentEnd = end
            }
        }
        if (!currentStart.isNaN()) total += currentEnd - currentStart
        return total
    }

    /** Returns a human-readable duplicate warning if any candidate overlaps an existing segment by >= 80%. */
    fun findDuplicateWarning(candidates: List<NewSegment>, existing: List<RawSegment>): String? {
        for (segment in candidates) {
            val match = existing.firstOrNull { old ->
                old.category == segment.category && old.actionType == segment.actionType && when (segment.actionType) {
                    SponsorBlock.ACTION_FULL -> true
                    SponsorBlock.ACTION_POI -> abs(old.startSec - segment.startSec) < 2.0
                    else -> {
                        val overlap = minOf(old.endSec, segment.endSec) - maxOf(old.startSec, segment.startSec)
                        val shorter = minOf(old.endSec - old.startSec, segment.endSec - segment.startSec)
                        shorter > 0 && overlap >= shorter * DUPLICATE_OVERLAP_RATIO
                    }
                }
            } ?: continue
            val label = categoryOf(match.category)?.label ?: match.category
            val range = when (match.actionType) {
                SponsorBlock.ACTION_FULL -> "整个视频"
                SponsorBlock.ACTION_POI -> formatTime(Math.round(match.startSec * 1000))
                else -> "${formatTime(Math.round(match.startSec * 1000))} – ${formatTime(Math.round(match.endSec * 1000))}"
            }
            return "与已有片段重叠：$label $range（票数 ${match.votes}）。重复提交可能被扣信誉，确认不是同一段吗？"
        }
        return null
    }

    fun buildSubmitPayload(
        bvid: String,
        cid: String,
        userId: String,
        userAgent: String,
        videoDurationSec: Double,
        segments: List<NewSegment>,
    ): String = JSONObject()
        .put("videoID", bvid)
        .put("cid", cid)
        .put("userID", userId)
        .put("userAgent", userAgent)
        .put("videoDuration", videoDurationSec)
        .put(
            "segments",
            JSONArray().apply {
                for (segment in segments) {
                    put(
                        JSONObject()
                            .put("segment", JSONArray().put(segment.startSec).put(segment.endSec))
                            .put("category", segment.category)
                            .put("actionType", segment.actionType),
                    )
                }
            },
        )
        .toString()

    fun parseUserInfo(body: String): SponsorUserInfo {
        val json = JSONObject(body)
        return SponsorUserInfo(
            userName = json.optString("userName"),
            segmentCount = json.optInt("segmentCount"),
            viewCount = json.optLong("viewCount"),
            minutesSaved = json.optDouble("minutesSaved", 0.0).takeIf { it.isFinite() } ?: 0.0,
            vip = json.optBoolean("vip"),
            warnings = json.optInt("warnings"),
            warningReason = json.optString("warningReason"),
            banned = json.optBoolean("banned"),
        )
    }

    enum class CapabilityRole { PRIMARY, READ_ONLY_PRIMARY, MIRROR, UNKNOWN }

    fun parseCapabilityRole(body: String): CapabilityRole = try {
        val json = JSONObject(body)
        when (json.optString("role")) {
            "primary" -> if (json.optBoolean("readOnly", false)) CapabilityRole.READ_ONLY_PRIMARY else CapabilityRole.PRIMARY
            "mirror" -> CapabilityRole.MIRROR
            else -> CapabilityRole.UNKNOWN
        }
    } catch (_: Exception) {
        CapabilityRole.UNKNOWN
    }

    private fun categorySummary(category: SegmentCategory): String = when (category) {
        SegmentCategory.SPONSOR -> "付费推广、推荐和直接广告。"
        SegmentCategory.SELFPROMO -> "UP 主引流、关注提醒、推广其他内容。"
        SegmentCategory.INTERACTION -> "点赞、投币、评论等互动号召。"
        SegmentCategory.INTRO -> "与正文关系不大的固定开场。"
        SegmentCategory.OUTRO -> "结束卡、鸣谢和结尾引导。"
        SegmentCategory.PREVIEW -> "下集预告、前情提要和重复回顾。"
        SegmentCategory.FILLER -> "与主线关系较弱的灌水片段。"
        SegmentCategory.MUSIC_OFFTOPIC -> "与内容无关的纯音乐或演奏片段。"
        SegmentCategory.PADDING -> "视频开头或结尾的黑屏、静止画面等无内容部分。"
        SegmentCategory.JUMPSCARE -> "突然的巨响、跳吓画面等。服务端标记为静音，本模块按跳过处理。"
        SegmentCategory.POI_HIGHLIGHT -> "值得直接空降或重点标记的内容。"
    }
}
