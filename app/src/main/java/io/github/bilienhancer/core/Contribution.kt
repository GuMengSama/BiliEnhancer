package io.github.bilienhancer.core

import kotlin.math.abs
import kotlin.math.roundToLong

/** One of the things the database has a name ([key]) for. Null [category] is the one that only labels whole videos. */
class MarkKind private constructor(val key: String, val label: String, private val category: SegmentCategory?) {
    private val taken: List<String> = category?.actions ?: listOf(SponsorBlock.ACTION_FULL)

    /** The actions to choose from when marking it here. This module cannot mute, so muting is only there where nothing else is. */
    val offered: List<String> = (taken - SponsorBlock.ACTION_MUTE).ifEmpty { taken }

    val shortestSkipSec: Double get() = category?.minSkipDurationSec ?: 0.0

    /** Its color for text, on a dark background if [night]. */
    fun ink(night: Boolean): Int = when {
        category == null -> if (night) 0xFF00C48C.toInt() else 0xFF00543A.toInt()
        night -> category.color or OPAQUE
        else -> category.solidColor
    }

    companion object {
        private const val OPAQUE = 0xFF shl 24

        val all: List<MarkKind> = SegmentCategory.entries.map { MarkKind(it.key, it.label, it) } +
            MarkKind(FullLabel.EXCLUSIVE_ACCESS.key, FullLabel.EXCLUSIVE_ACCESS.label, null)

        fun of(key: String): MarkKind? = all.firstOrNull { it.key == key }

        /** What people may propose that [segment] is instead. The servers want the same action, and never move a label of a whole video. */
        fun insteadOf(segment: RawSegment): List<MarkKind> =
            if (segment.actionType == SponsorBlock.ACTION_FULL) emptyList()
            else all.filter { it.key != segment.category && segment.actionType in it.taken }

        /** What [action] does to a segment of the category [key], in this module. */
        fun actionLabel(action: String, key: String): String = when (action) {
            SponsorBlock.ACTION_SKIP -> "跳过"
            SponsorBlock.ACTION_FULL -> "整个视频"
            SponsorBlock.ACTION_POI -> "精彩时刻"
            SponsorBlock.ACTION_MUTE -> if (key == SegmentCategory.JUMPSCARE.key) "静音，这里会跳过" else "静音，这里不处理"
            else -> action
        }
    }
}

/** A segment ready for the servers. */
data class NewSegment(val startSec: Double, val endSec: Double, val category: String, val actionType: String)

/** A segment as the person fills it in, first at [positionMs]. [from] and [to] are what they typed. */
class Draft(positionMs: Long) {
    var kind: MarkKind = MarkKind.all.first()
        set(value) {
            field = value
            if (action !in value.offered) action = value.offered.first()
        }
    var action: String = kind.offered.first()
        private set
    var from: String = Timecode.precise(positionMs)
    var to: String = from

    /** Everything the person chose and typed so far. */
    val content: List<String> get() = listOf(kind.key, action, from, to)

    fun switchAction() {
        action = kind.offered.run { get((indexOf(action) + 1) % size) }
    }
}

/** Something about a [Draft] that the servers would refuse. The message is for the person. */
class DraftProblem(message: String) : Exception(message)

/** Turns what a person filled in for a video of [lengthSec] seconds (null when unknown) into segments the servers take. */
class Submission(private val lengthSec: Double?) {
    /** A [DraftProblem] when any of [drafts] is not fit to send. */
    fun prepare(drafts: List<Draft>): Result<List<NewSegment>> = try {
        demand(drafts.isNotEmpty()) { "还没有片段，先添加一个" }
        val segments = drafts.mapIndexed { at, draft -> segmentOf(draft, "第 ${at + 1} 段") }
        demand(lengthSec == null || coveredSec(segments) <= lengthSec * MOST_COVERED) { "这些片段加起来超过了视频的八成，服务器不收" }
        Result.success(segments)
    } catch (problem: DraftProblem) {
        Result.failure(problem)
    }

    private fun segmentOf(draft: Draft, name: String): NewSegment {
        val kind = draft.kind
        if (draft.action == SponsorBlock.ACTION_FULL) return NewSegment(0.0, 0.0, kind.key, draft.action)
        val isMoment = draft.action == SponsorBlock.ACTION_POI
        val from = Timecode.parse(draft.from)
        val to = if (isMoment) from else Timecode.parse(draft.to)
        if (from == null || to == null) throw DraftProblem("${name}的时间看不懂，写成 1:23.5 或 83.5 这样")
        demand(lengthSec == null || to < lengthSec + ROUNDING_SEC) { "${name}超出了视频的长度" }
        val end = minOf(to, lengthSec ?: to)
        val start = if (isMoment) end else from
        if (isMoment) {
            demand(start >= EARLIEST_MOMENT_SEC) { "${name}太靠前，视频开头 2 秒内不能标精彩时刻" }
        } else {
            demand(end > start) { "${name}的结束要比开始晚" }
            val tooShort = draft.action == SponsorBlock.ACTION_SKIP && end - start < kind.shortestSkipSec
            demand(!tooShort) { "${name}太短，${kind.label}最短 ${kind.shortestSkipSec.toInt()} 秒" }
        }
        return NewSegment(start, end, kind.key, draft.action)
    }

    private inline fun demand(met: Boolean, problem: () -> String) {
        if (!met) throw DraftProblem(problem())
    }

    companion object {
        /** The last moment of a video, as [Timecode.precise] writes it, can be this much too late. */
        private const val ROUNDING_SEC = 0.1
        private const val EARLIEST_MOMENT_SEC = 2.0
        private const val MOST_COVERED = 0.8
        private const val SAME_SHARE = 0.8
        private const val SAME_MOMENT_SEC = 2.0

        /** How much of the video [segments] cover together. The servers do not count black borders. */
        internal fun coveredSec(segments: List<NewSegment>): Double {
            var covered = 0.0
            var reached = 0.0
            for (segment in segments.sortedBy { it.startSec }) {
                if (segment.category == SegmentCategory.PADDING.key || segment.endSec <= reached) continue
                covered += segment.endSec - maxOf(segment.startSec, reached)
                reached = segment.endSec
            }
            return covered
        }

        /** The one of [known] that already marks what [segment] marks. */
        fun twinOf(segment: NewSegment, known: List<RawSegment>): RawSegment? = known
            .filter { it.category == segment.category && it.actionType == segment.actionType }
            .firstOrNull { old ->
                when (segment.actionType) {
                    SponsorBlock.ACTION_FULL -> true
                    SponsorBlock.ACTION_POI -> abs(old.startSec - segment.startSec) < SAME_MOMENT_SEC
                    else -> {
                        val shared = minOf(old.endSec, segment.endSec) - maxOf(old.startSec, segment.startSec)
                        shared > 0 && shared >= SAME_SHARE * minOf(old.endSec - old.startSec, segment.endSec - segment.startSec)
                    }
                }
            }
    }
}

/** Which part of the video it is about, as text. */
fun RawSegment.span(): String = when (actionType) {
    SponsorBlock.ACTION_FULL -> "整个视频"
    SponsorBlock.ACTION_POI -> Timecode.precise(startMs)
    else -> "${Timecode.precise(startMs)} – ${Timecode.precise((endSec * 1000).roundToLong())}"
}

val RawSegment.startMs: Long get() = (startSec * 1000).roundToLong()
