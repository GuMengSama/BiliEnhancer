package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppListPrivacyTest {
    private fun rule(name: String) = appListPrivacyRules.single { it.target.name == name && it.target != STORED_EVENT_CTOR }

    private fun Rule.Method.run(call: Call): Pair<Outcome, Long> = Blocked.tally { decide(call) }

    private fun queued(event: String, fields: Map<String, String>?, extra: Map<String, String>?) =
        Call(listOf("log", event, 0, 4, fields, extra, null), Void.TYPE)

    @Test
    fun queuedAppListRowsReplayWithoutPackagesOrCountAndTheStoredMapsStay() {
        val stored = mapOf("applist" to "U2FsdGVkX1%2Bencrypted", "cnt" to "37")

        val (outcome, blocked) = rule("<init>").run(queued("ad.startup.applist.sys", null, stored))

        assertEquals(Outcome.Rewrite(listOf("log", "ad.startup.applist.sys", 0, 4, null, emptyMap<String, String>(), null)), outcome)
        assertEquals(0L, blocked)
        assertEquals("37", stored["cnt"])
    }

    @Test
    fun otherEventsAndAlreadyEmptyRowsAreLeftAlone() {
        val ctor = rule("<init>")

        assertEquals(Outcome.Proceed, ctor.run(queued("ad.startup.other.sys", null, mapOf("applist" to "x"))).first)
        assertEquals(Outcome.Proceed, ctor.run(queued("ad.startup.applist.sys", emptyMap(), null)).first)
        assertNull(withoutAppList(null, mapOf("applist" to "x")))
    }

    @Test
    fun theProbesLogLinesAreDroppedAndOtherTagsKept() {
        val log = rule("d")
        fun line(tag: String, text: String) = log.run(Call(listOf(tag, text), Void.TYPE))

        assertEquals(Outcome.Return(null) to 0L, line("ad-applist", "[{\"p\":\"com.eg.android.AlipayGphone\"}]"))
        assertEquals(Outcome.Return(null) to 0L, line("ad-applist", "real-time probes: 1,0,1"))
        assertEquals(Outcome.Return(null) to 0L, line("ad-applist", "U2FsdGVkX1%2Bencrypted"))
        assertEquals(Outcome.Proceed to 0L, line("GAd", "[GAdReport] installed"))
    }

    @Test
    fun theReplayRuleTargetsTheSharedNeuronConstructor() {
        assertEquals(NEURON_EVENT_CTOR, rule("<init>").target)
    }
}
