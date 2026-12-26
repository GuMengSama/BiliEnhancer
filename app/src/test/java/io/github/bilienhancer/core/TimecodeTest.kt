package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimecodeTest {
    @Test
    fun clockCountsHoursAndPreciseDoesNot() {
        assertEquals(listOf("00:00", "01:15", "59:59", "1:01:05"), listOf(0L, 75, 3599, 3665).map(Timecode::clock))
        assertEquals(
            listOf("0:00.0", "0:00.0", "1:23.5", "10:05.2", "1:00.0", "61:05.0"),
            listOf(-5L, 0, 83_500, 605_240, 59_960, 3_665_000).map(Timecode::precise),
        )
    }

    @Test
    fun parseTakesWhatPeopleType() {
        val typed = mapOf(
            "42.5" to 42.5, "90" to 90.0, ".5" to 0.5, "7." to 7.0, " 1:23.5 " to 83.5, "1：23.5" to 83.5, "１：２３．５" to 83.5,
            "75:03.0" to 4503.0, "1:01:01.2" to 3661.2,
        )
        for ((text, seconds) in typed) assertEquals(text, seconds, Timecode.parse(text)!!, 1e-9)
        for (text in listOf("", ":", "1:", "1:65", "1:60:00", "1:2:3:4", "-5", "1e3", "NaN", "abc", "١:٢٣", "9".repeat(310))) assertNull(text, Timecode.parse(text))
    }

    @Test
    fun parseReadsBackWhatPreciseWrites() {
        for (ms in 0L..4_000_000L step 77_700) assertEquals(ms / 1000.0, Timecode.parse(Timecode.precise(ms))!!, 0.05)
    }
}
