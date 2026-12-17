package io.github.bilienhancer.core

/** One clock per page. Only continuous playback observed from the opening can qualify for a late skip. */
internal class SponsorPlayback {
    private var previousMs = -1
    private var previousTime = 0L
    var continuousIntro = true
        private set
    var speed = 1f
        private set

    fun sought() {
        continuousIntro = false
        previousMs = -1
    }

    fun sample(position: Int, now: Long, reportedSpeed: Float?) {
        val elapsed = now - previousTime
        val advanced = position - previousMs
        val reported = reportedSpeed?.takeIf { it in 0.1f..8f }
        if (previousMs < 0) {
            if (position !in 0 until Skipper.ENTRY_MS) continuousIntro = false
        } else {
            val expected = (elapsed.coerceAtLeast(0) * (reported ?: speed)).toLong()
            if (advanced < -100 || advanced > expected + 600) continuousIntro = false
            if (reported == null && elapsed in 200..2000 && advanced > 0) {
                val estimate = advanced.toFloat() / elapsed
                if (estimate in 0.25f..4f) speed = estimate
            }
        }
        if (reported != null) speed = reported
        previousMs = position
        previousTime = now
    }
}
