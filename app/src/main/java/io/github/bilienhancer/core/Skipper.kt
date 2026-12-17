package io.github.bilienhancer.core

sealed interface Step {
    /** Seek to the segment's end automatically. */
    data class Skip(val segment: Segment) : Step

    /** Show a manual-skip prompt for [segment]. */
    data class Prompt(val segment: Segment) : Step

    /** A segment starts before the next tick: look again after [afterMs]. */
    data class Recheck(val afterMs: Int) : Step

    data object Play : Step
}

/**
 * Playback that enters an auto-skip segment within [ENTRY_MS] of its start skips it once, and entering a manual-skip
 * segment within [ENTRY_MS] (or landing inside one right after an auto-skip) emits [Step.Prompt] once. A seek that
 * lands deeper plays it, so dragging back is how the user watches one. A segment just skipped or prompted is not
 * triggered again until playback is before its start, so a seek that lands short of its end cannot loop.
 * Both lists are sorted and do not overlap within themselves.
 */
class Skipper(
    private val segments: List<Segment>,
    private val manual: List<Segment> = emptyList(),
) {
    private var skipped: Segment? = null
    private var prompted: Segment? = null
    private var skipLanding: Int? = null

    private var lateIntro = false
    private var earlyAutoLanding = false
    private var earlyManualLanding = false
    private var previousPosition = 0

    /** Lets the next sample catch an opening auto segment that loaded after its entry window. */
    fun allowLateIntro() {
        lateIntro = true
    }

    /** Suppresses segments at the intended destination, including a slightly early seek landing. */
    fun suppressAt(position: Int) {
        lateIntro = false
        skipLanding = null
        segments.firstOrNull { position >= it.start && position < it.end }?.let {
            skipped = it
            earlyAutoLanding = true
        }
        manual.firstOrNull { position >= it.start && position < it.end }?.let {
            prompted = it
            earlyManualLanding = true
        }
        previousPosition = position
    }

    /** Called with the media position in milliseconds and playback speed. Recheck delays use wall time. */
    fun step(position: Int, speed: Float = 1f): Step {
        skipped?.let {
            if (position >= it.start) {
                earlyAutoLanding = false
            } else if (!earlyAutoLanding || it.start - position > EARLY_LANDING_MS ||
                (previousPosition < it.start && position < previousPosition)
            ) {
                skipped = null
                earlyAutoLanding = false
            }
        }
        prompted?.let {
            if (position >= it.start) {
                earlyManualLanding = false
            } else if (!earlyManualLanding || it.start - position > EARLY_LANDING_MS ||
                (previousPosition < it.start && position < previousPosition)
            ) {
                prompted = null
                earlyManualLanding = false
            }
        }
        previousPosition = position

        val catchIntro = lateIntro && position < LATE_INTRO_MS
        lateIntro = false
        var nextStart = Int.MAX_VALUE
        for (segment in segments) {
            if (segment.start > position) {
                nextStart = segment.start
                break
            }
            if (segment != skipped && position < segment.end &&
                (position - segment.start < ENTRY_MS || (catchIntro && segment.start < ENTRY_MS))
            ) {
                skipped = segment
                earlyAutoLanding = false
                skipLanding = segment.end
                return Step.Skip(segment)
            }
        }

        val landed = skipLanding
        val nearLanding = landed != null && position >= landed && position - landed < ENTRY_MS
        if (landed != null && !nearLanding) skipLanding = null

        for (segment in manual) {
            if (segment.start > position) {
                nextStart = minOf(nextStart, segment.start)
                break
            }
            if (segment != prompted && position < segment.end &&
                (position - segment.start < ENTRY_MS || nearLanding)
            ) {
                prompted = segment
                earlyManualLanding = false
                skipLanding = null
                return Step.Prompt(segment)
            }
        }

        if (nextStart == Int.MAX_VALUE) return Step.Play
        val rate = if (speed.isFinite() && speed > 0f) speed else 1f
        val delay = (nextStart.toDouble() - position) / rate
        return if (delay < TICK_MS) Step.Recheck(kotlin.math.ceil(delay).toInt()) else Step.Play
    }

    companion object {
        const val TICK_MS = 1000
        const val ENTRY_MS = 2000
        private const val EARLY_LANDING_MS = 1000
        private const val LATE_INTRO_MS = 10_000
    }
}
