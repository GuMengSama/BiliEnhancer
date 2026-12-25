package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppListPrivacyTest {
    private fun rule(name: String) = appListPrivacyRules.single { it.target.name == name && it.target !in setOf(STORED_EVENT_CTOR, KMP_STORED_EVENT_CTOR) }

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
    fun queuedStartupAppListRowsLoseThePackagesInBothQueues() {
        val stored = mapOf("applist" to "U2FsdGVkX1%2Bencrypted")

        val (legacy, blocked) = rule("<init>").run(queued("main.startup.applist.sys", null, stored))
        val pushRow = listOf(4, "id", "main.startup.applist.sys", null, 0L, 0, null, stored, 1)
        val (pushQueue) = appListPrivacyRules.single { it.target == STORED_EVENT_CTOR }.run(Call(pushRow, Void.TYPE))

        assertEquals(Outcome.Rewrite(listOf("log", "main.startup.applist.sys", 0, 4, null, emptyMap<String, String>(), null)), legacy)
        assertEquals(Outcome.Rewrite(pushRow.toMutableList().apply { this[7] = emptyMap<String, String>() }), pushQueue)
        assertEquals(0L, blocked)
        assertEquals(mapOf("cnt" to "37"), withoutAppList("main.startup.applist.sys", mapOf("applist" to "x", "cnt" to "37")))
    }

    @Test
    fun theStartupProbeNeverRunsAndCountsOnce() {
        val probe = rule("isTodayFirstAppCoexist")

        assertEquals(STARTUP_APP_LIST_PROBE, probe.target)
        assertEquals(false, probe.optional)
        val (outcome, count) = probe.run(Call(emptyList(), Boolean::class.javaPrimitiveType!!))
        val transform = outcome as Outcome.Transform
        assertEquals(false, transform.result(true))
        assertEquals(false, transform.result(false))
        assertEquals(1L, count)
    }

    @Test
    fun previouslyScheduledReportsStopWithoutInterceptingOtherStatistics() {
        fun report(event: String) = rule("report").run(Call(listOf(false, 4, event, mapOf("applist" to "secret"), "", 1, false), Void.TYPE))
        assertEquals(Outcome.Return(null) to 1L, report("main.startup.applist.sys"))
        assertEquals(Outcome.Proceed to 0L, report("app.active.startup-infra.sys"))
    }

    @Test
    fun theSignInReportStopsAndItsQueuedRowsLoseThePackages() {
        val extras = mapOf("applist" to "U2FsdGVkX1%2Bencrypted")

        assertEquals(Outcome.Return(null) to 1L, rule("report").run(Call(listOf(true, 4, "main.login.applist.sys", extras, "", 1, false), Void.TYPE)))
        assertEquals(
            Outcome.Rewrite(listOf("log", "main.login.applist.sys", 0, 4, null, emptyMap<String, String>(), null)),
            rule("<init>").run(queued("main.login.applist.sys", null, extras)).first,
        )
    }

    @Test
    fun theHostNeverGetsTheInstalledPackages() {
        assertEquals(Outcome.Return(emptyList<Any>()) to 0L, rule("getInstalledApps").run(Call(emptyList(), List::class.java)))
    }

    @Test
    fun theStartupUploadIsNeverSentAndCounts() {
        assertEquals(Outcome.Return(null) to 1L, rule("executeExClimbAppleTrees").run(Call(listOf("request"), Any::class.java)))
    }

    @Test
    fun onlyTheAppListHeaderIsLeftOffARequest() {
        val builder = Any()
        fun header(name: String) = rule("addHeader").run(Call(listOf(name, "value"), Any::class.java, receiver = builder)).first

        assertEquals(Outcome.Return(builder), header("AppList"))
        assertEquals(Outcome.Proceed, header("Buvid"))
    }

    @Test
    fun otherEventsAndAlreadyEmptyRowsAreLeftAlone() {
        val ctor = rule("<init>")

        assertEquals(Outcome.Proceed, ctor.run(queued("ad.startup.other.sys", null, mapOf("applist" to "x"))).first)
        assertEquals(Outcome.Proceed, ctor.run(queued("ad.startup.applist.sys", emptyMap(), null)).first)
        assertEquals(Outcome.Proceed, ctor.run(queued("main.startup.applist.sys", null, mapOf("cnt" to "37"))).first)
        assertEquals(Outcome.Proceed, ctor.run(queued("main.startup.other.sys", null, mapOf("applist" to "x"))).first)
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
    fun theFingerprintsPackageReportStopsAndItsQueuedRowsLoseThePackages() {
        val extras = mapOf("from_appinfo_sys" to "[com.android.settings]", "from_appinfo_app" to "[com.tencent.mm]",
            "from_appinfo_queryIntent" to "[com.tencent.mm]", "from_appinfo_query_missing" to "[]", "oem_runtime_permission" to "false")
        fun track(event: String) = rule("trackT").run(Call(listOf(false, event, extras, 1, null), Void.TYPE))

        assertEquals(Outcome.Return(null) to 1L, track("privacy.applist"))
        assertEquals(Outcome.Proceed to 0L, track("infra.setup"))
        assertEquals(mapOf("oem_runtime_permission" to "false"), withoutAppList("privacy.applist", extras))
    }
}
