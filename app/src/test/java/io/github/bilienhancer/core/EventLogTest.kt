package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EventLogTest {
    private var now = 0L
    private val told = ArrayList<Boolean>()
    private val log = EventLog({ now }, limit = 4).apply { onChange = { told.add(it) } }

    @Test
    fun aThousandOfTheSameAreOneWithItsFirstAndLastTime() {
        repeat(1000) {
            now = 10L + it
            log.emit(EventCode.ADAPTER_PASSTHROUGH, EventSource(point = "moss"), IllegalStateException("n$it"))
        }
        val record = log.records().single()
        assertEquals(listOf(1000L, 10L, 1009L), listOf(record.count, record.first, record.last))
        assertEquals("the first one is kept", "IllegalStateException: n0", record.error?.error)
        assertTrue(record.error!!.frames.isNotEmpty())
        assertEquals(0L, log.dropped)
    }

    @Test
    fun anotherErrorAnotherPlaceAndAFailureAfterItRecoveredAreTheirOwn() {
        val moss = EventSource(point = "moss")
        log.emit(EventCode.POINT_NOT_FOUND, moss, null)
        log.emit(EventCode.POINT_NOT_FOUND, moss, ClassNotFoundException("a"))
        now = 5
        log.recovered("moss")
        log.recovered("moss")
        now = 9
        log.emit(EventCode.POINT_NOT_FOUND, moss, null)
        assertEquals(listOf(5L, 5L, null), log.records().map { it.recovered })
        assertEquals("each event and the one recovery", 4, told.size)
    }

    @Test
    fun aFullLogGivesUpWhatRecoveredAndWhatOnlyInformsButNeverTheFirstFailures() {
        log.emit(EventCode.RULE_THROWN, EventSource("a"), null)
        log.emit(EventCode.CONFIG_CHANGED, EventSource(), null)
        log.emit(EventCode.POINT_NOT_FOUND, EventSource(point = "p"), null)
        log.recovered("p")
        log.emit(EventCode.RULE_THROWN, EventSource("b"), null)
        for (key in listOf("c", "d", "e", "f")) log.emit(EventCode.RULE_THROWN, EventSource(key), null)
        assertEquals(listOf("a", "b", "c", "d"), log.records().map { it.source.feature })
        assertEquals(4L, log.dropped)
    }

    @Test
    fun aListenerThatThrowsNeitherReachesTheCallerNorLogsAgain() {
        var calls = 0
        log.onChange = {
            calls++
            error("disk full")
        }
        log.emit(EventCode.RULE_THROWN, EventSource("a"), null)
        assertEquals(1, calls)
        assertEquals(1, log.records().size)
        assertEquals(1L, log.dropped)
    }

    @Test
    fun onlyTheFirstOfAKindThatSwitchesSomethingOffIsUrgent() {
        log.emit(EventCode.RULE_THROWN, EventSource("a"), null)
        log.emit(EventCode.RULE_THROWN, EventSource("a"), null)
        log.emit(EventCode.POINT_NOT_FOUND, EventSource(point = "p"), null)
        assertEquals(listOf(true, false, false), told)
    }
}
