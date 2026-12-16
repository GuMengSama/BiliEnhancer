package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PermissionPrivacyTest {
    private val rules = permissionPrivacy.rules.filterIsInstance<Rule.Method>()

    private fun rule(target: MethodRef) = rules.single { it.target == target }

    private fun Rule.Method.run(call: Call): Pair<Outcome, Long> = Blocked.tally { decide(call) }

    private fun statusMap() = hashMapOf(
        "phone_access" to "close", "location_access" to "open", "calendar_access" to "close", "camera_access" to "open",
        "microphone_access" to "close", "storage_access" to "open", "ad_recommend_access" to "open",
    )

    private fun report(event: String, map: Map<String, String>?) =
        rule(NEURONS_REPORT_FULL).run(Call(listOf(false, 4, event, map, "001538", 1, false), Void.TYPE))

    @Test
    fun theLaunchReportIsDroppedAndCountedOnce() {
        val host = statusMap()

        assertEquals(Outcome.Return(null) to 1L, report("app.active.access-status.sys", host))
        assertEquals("close", host["phone_access"])
    }

    @Test
    fun otherReportsPassUntouched() {
        assertEquals(Outcome.Proceed to 0L, report("app.active.startup-infra.sys", statusMap()))
        assertEquals(Outcome.Proceed to 0L, report("main.startup.applist.sys", null))
    }

    @Test
    fun theHookSitsOnTheOverloadEveryMapReportEndsIn() {
        assertEquals(false, rule(NEURONS_REPORT_FULL).optional)
        assertEquals(
            listOf("boolean", "int", "java.lang.String", "java.util.Map", "java.lang.String", "int", "boolean"),
            NEURONS_REPORT_FULL.params,
        )
    }

    @Test
    fun legacyQueueRowsReplayWithoutStatesAndTheStoredMapStays() {
        val stored = statusMap().apply { put("session", "s") }
        val row = listOf<Any?>("log", "app.active.access-status.sys", 0, 4, null, stored, null)

        val (outcome, blocked) = rule(NEURON_EVENT_CTOR).run(Call(row, Void.TYPE))

        assertEquals(Outcome.Rewrite(row.toMutableList().apply { this[5] = mapOf("session" to "s") }), outcome)
        assertEquals(0L, blocked)
        assertEquals("open", stored["camera_access"])
    }

    @Test
    fun secondQueueRowsReplayWithoutStates() {
        val row = listOf<Any?>(4, "id", "app.active.access-status.sys", null, 0L, 0, null, statusMap(), 1)

        val (outcome) = rule(STORED_EVENT_CTOR).run(Call(row, Void.TYPE))

        assertEquals(Outcome.Rewrite(row.toMutableList().apply { this[7] = emptyMap<String, String>() }), outcome)
    }

    @Test
    fun otherRowsAndScrubbedOnesAreLeftAlone() {
        val ctor = rule(NEURON_EVENT_CTOR)

        assertEquals(Outcome.Proceed, ctor.decide(Call(listOf("log", "app.active.startup-infra.sys", 0, 4, null, statusMap(), null), Void.TYPE)))
        assertEquals(Outcome.Proceed, ctor.decide(Call(listOf("log", "app.active.access-status.sys", 0, 4, null, emptyMap<String, String>(), null), Void.TYPE)))
        assertNull(withoutPermissionStatus("app.active.access-status.sys", null))
        assertNull(withoutPermissionStatus(null, statusMap()))
    }
}
