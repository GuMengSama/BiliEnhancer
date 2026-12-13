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

    /** Called with the player position in milliseconds every [TICK_MS] while it plays, and after each seek. */
    fun step(position: Int): Step {
        skipped?.let { if (position < it.start) skipped = null }
        prompted?.let { if (position < it.start) prompted = null }

        segments.firstOrNull { it != skipped && position >= it.start && position < it.end && position - it.start < ENTRY_MS }
            ?.let {
                skipped = it
                skipLanding = it.end
                return Step.Skip(it)
            }

        val landed = skipLanding
        val nearLanding = landed != null && position >= landed && position - landed < ENTRY_MS
        if (landed != null && !nearLanding) skipLanding = null

        manual.firstOrNull { seg ->
            seg != prompted && position >= seg.start && position < seg.end &&
                (position - seg.start < ENTRY_MS || nearLanding)
        }?.let {
            prompted = it
            skipLanding = null
            return Step.Prompt(it)
        }

        val nextAuto = segments.firstOrNull { it.start > position }?.start
        val nextManual = manual.firstOrNull { it.start > position }?.start
        val nextStart = listOfNotNull(nextAuto, nextManual).minOrNull() ?: return Step.Play
        return if (nextStart - position < TICK_MS) Step.Recheck(nextStart - position) else Step.Play
    }

    companion object {
        const val TICK_MS = 1000
        const val ENTRY_MS = 2000
    }
}
