package io.github.bilienhancer.core

import java.text.Normalizer

/** Moments of a video, as text and back. */
object Timecode {
    /** Hours and minutes are optional. Not `\d`, which on Android takes the digits of every script. */
    private val TYPED = Regex("""(?:(?:([0-9]{1,3}):)?([0-9]{1,5}):)?([0-9]{1,9}(?:\.[0-9]*)?|\.[0-9]+)""")

    /** To the second, as Bilibili's player shows it: `01:15`, and `1:01:05` from an hour on. */
    fun clock(seconds: Long): String {
        val minutes = seconds / 60
        val rest = twoDigits(seconds % 60)
        return if (minutes < 60) "${twoDigits(minutes)}:$rest" else "${minutes / 60}:${twoDigits(minutes % 60)}:$rest"
    }

    /** To the tenth of a second, for marking segments: `1:23.5`. An hour is 60 minutes here. */
    fun precise(ms: Long): String {
        val tenths = (ms.coerceIn(0, Long.MAX_VALUE - 50) + 50) / 100
        return "${tenths / 600}:${twoDigits(tenths / 10 % 60)}.${tenths % 10}"
    }

    /** The seconds that [typed] means: `42.5`, `1:23.5` or `1:01:01.2`, in full-width characters too. Null when it is no time. */
    fun parse(typed: String): Double? {
        val (hours, minutes, seconds) = TYPED.matchEntire(Normalizer.normalize(typed, Normalizer.Form.NFKC).trim())?.destructured ?: return null
        val overflows = minutes.isNotEmpty() && seconds.toDouble() >= 60 || hours.isNotEmpty() && minutes.toInt() >= 60
        if (overflows) return null
        return (hours.ifEmpty { "0" }.toInt() * 60 + minutes.ifEmpty { "0" }.toInt()) * 60 + seconds.toDouble()
    }

    private fun twoDigits(number: Long) = number.toString().padStart(2, '0')
}
