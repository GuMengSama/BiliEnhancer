package io.github.bilienhancer.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionsTest {
    @Test
    fun sinceIsInclusiveAndUntilIsExclusive() {
        val range = Versions(since = 5, until = 9)
        assertFalse(4L in range)
        assertTrue(5L in range)
        assertTrue(8L in range)
        assertFalse(9L in range)
    }

    @Test
    fun anOpenEndReachesToInfinity() {
        assertTrue(Long.MAX_VALUE in Versions(since = 5))
        assertFalse(4L in Versions(since = 5))
        assertTrue(Long.MIN_VALUE in Versions(until = 5))
        assertFalse(5L in Versions(until = 5))
        assertTrue(0L in Versions.ALL)
    }

    @Test
    fun anEmptyRangeIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { Versions(since = 5, until = 5) }
        assertThrows(IllegalArgumentException::class.java) { Versions(since = 6, until = 5) }
    }
}
