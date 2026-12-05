package io.github.bilienhancer.core

sealed interface Step {
    /** Seek to the segment's end. */
    data class Skip(val segment: Segment) : Step

    /** A segment starts before the next tick: look again after [afterMs]. */
    data class Recheck(val afterMs: Int) : Step

    data object Play : Step
}

/**
 * Playback that enters a segment within [ENTRY_MS] of its start skips it once. A seek that lands deeper plays it, so
 * dragging back is how the user watches one. The segment just skipped is not skipped again until playback is before
 * its start, so a seek that lands short of its end cannot loop. [segments] are sorted and do not overlap.
 */
class Skipper(private val segments: List<Segment>) {
    private var skipped: Segment? = null

    /** Called with the player position in milliseconds every [TICK_MS] while it plays, and after each seek. */
    fun step(position: Int): Step {
        skipped?.let { if (position < it.start) skipped = null }
        segments.firstOrNull { it != skipped && position >= it.start && position < it.end && position - it.start < ENTRY_MS }
            ?.let {
                skipped = it
                return Step.Skip(it)
            }
        val next = segments.firstOrNull { it.start > position } ?: return Step.Play
        return if (next.start - position < TICK_MS) Step.Recheck(next.start - position) else Step.Play
    }

    companion object {
        const val TICK_MS = 1000
        const val ENTRY_MS = 2000
    }
}
