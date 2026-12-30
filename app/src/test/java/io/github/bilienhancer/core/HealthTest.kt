package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthTest {
    private val feature = Features.byKey(Features.FEED_AD)!!
    private val point = feature.rules.single().point
    private val origin = Origin("RUNRUN", "REPREP", 1, 1)

    private fun report(status: HookStatus?, vararg rules: RuleReport, at: PointStatus = PointStatus.Installed(Locator.NAME), calls: Long = 0) = Diagnostics(
        Contract.HOST_PACKAGE, null, null, "remote", null, listOf(PointReport(point, at, calls)), listOfNotNull(status?.let { FeatureReport(feature.key, it) }),
        origin = origin, rules = rules.toList(),
    )

    private fun rule(runs: Long, hits: Long? = 0, counted: Long = 0, idle: String = "") = RuleReport(feature.key, 0, "method x", runs, hits, counted, idle)

    private fun Diagnostics.of(key: String = feature.key) = health().first { it.feature.key == key }

    @Test
    fun onlyItsOwnRulesInThisRunSayThatAFeatureRan() {
        val called = report(HookStatus.Active(blocked = 99), rule(runs = 0), calls = 17).of()
        assertEquals("the point was called for others, and the count is from before", Health.IDLE, called.health)
        assertEquals("1/1 17 0", called.work.single().let { "${it.installed}/${it.required} ${it.calls} ${it.runs}" })
        assertEquals(Health.RAN, report(HookStatus.Active(0), rule(runs = 2)).of().health)
        assertEquals("the rules did not fit", Health.UNKNOWN, report(HookStatus.Active(3)).copy(omitted = mapOf(DiagnosticsCodec.RULE to 4)).of().health)
        assertEquals("not in the report", Health.UNKNOWN, report(null).of().health)
        assertEquals(Health.OFF to Health.NOT_APPLICABLE, report(HookStatus.Off).of().health to report(HookStatus.NotApplicable).of().health)
    }

    @Test
    fun aMissingPointIsAFaultOnceItWasLookedFor() {
        val unhooked = HookStatus.Unhooked(listOf(point))
        assertEquals(Health.FAILED, report(unhooked, rule(0, idle = "unhooked"), at = PointStatus.NotFound("gone")).of().health)
        assertEquals("still looked for", Health.IDLE, report(unhooked, rule(0, idle = "unhooked"), at = PointStatus.Pending).of().health)
        assertEquals(Health.FAILED, report(HookStatus.Failed("boom"), rule(3)).of().health)
    }

    @Test
    fun countsNormalMissesAndWhatRecoveredAreNoErrorsOfNow() {
        val source = EventSource(feature.key, 0, point)
        val events = listOf(
            EventRecord(EventCode.CONFIG_CHANGED, source, 9, 1, 2), EventRecord(EventCode.FEED_NO_MATCH, source, 50, 1, 2),
            EventRecord(EventCode.HOOK_INSTALL_FAILED, source, 3, 1, 2, recovered = 5), EventRecord(EventCode.POINT_NOT_FOUND, EventSource(point = point), 2, 1, 2, recovered = 5),
        )
        val healthy = report(HookStatus.Active(0), rule(1)).copy(events = events, branches = listOf(Branch(feature.key, EventCode.FEED_UNREADABLE, 7, 1, 2)))
        assertEquals(Health.RAN to emptyList<EventRecord>(), healthy.of().let { it.health to it.work.single().errors })
        assertFalse("a run is not kept for what recovered", healthy.hasFault)
        val failing = EventRecord(EventCode.ADAPTER_PASSTHROUGH, source, 4, 1, 2)
        assertEquals(listOf(failing), healthy.copy(events = events + failing).of().work.single().errors)
    }

    @Test
    fun oneBrokenProcessOfSeveralIsAPart() {
        val reward = Features.byKey(Features.REWARD_AD)!!
        val web = reward.subprocesses.first()
        val rules = listOf(RuleReport(reward.key, 0, "x", 0, null, 0))
        val report = Diagnostics(
            Contract.HOST_PACKAGE, null, null, "remote", null, emptyList(), listOf(FeatureReport(reward.key, HookStatus.Active(0))), origin = origin, rules = rules,
            elsewhere = listOf(ProcessFaults(web, emptyList(), listOf(FeatureReport(reward.key, HookStatus.Failed("boom"))))),
        )
        assertEquals(Health.PARTIAL, report.of(reward.key).health)
        val ownFailed = report.copy(features = listOf(FeatureReport(reward.key, HookStatus.Failed("boom"))), elsewhere = listOf(ProcessFaults(web, emptyList(), emptyList(), rules = rules)))
        assertEquals("the other one still works", Health.PARTIAL, ownFailed.of(reward.key).health)
        assertEquals("it said nothing", Health.FAILED, ownFailed.copy(elsewhere = emptyList()).of(reward.key).health)
    }

    @Test
    fun faultsComeFirstAndAFeatureThatNeedsAnotherSaysSo() {
        assertEquals(feature.key, report(HookStatus.Failed("x")).health().first().feature.key)
        assertEquals("other", report(HookStatus.Active(0), rule(0, idle = "needs other")).of().waitsFor)
        assertNull(report(HookStatus.Active(0), rule(0)).of().waitsFor)
    }

    @Test
    fun aNewSettingIsNotTakenForOneBilibiliHasRead() {
        fun check(report: Diagnostics, on: Boolean, revision: String?) =
            report.configCheck(flags(booleans = mapOf(feature.key to on), strings = revision?.let { mapOf(Contract.KEY_CONFIG_REVISION to it) }.orEmpty()))
        val on = report(HookStatus.Active(0)).copy(revision = "REV2")
        assertEquals(ConfigCheck.APPLIED, check(on, true, "REV2"))
        assertEquals("only saved again", ConfigCheck.OUTDATED, check(on, true, "REV3"))
        assertEquals("switched off since", ConfigCheck.OUTDATED, check(on.copy(revision = null), false, "REV3"))
        assertEquals("an older module in Bilibili", ConfigCheck.UNCONFIRMED, check(on.copy(revision = null), true, "REV3"))
        assertEquals("an older module app wrote it", ConfigCheck.UNCONFIRMED, check(on.copy(revision = null), true, null))
        assertEquals(ConfigCheck.DEFAULTS, check(on.copy(config = "defaults (x)"), true, "REV2"))
        val restart = Features.all.first { it.needsRestart && !it.alwaysOn && !it.defaultOn }
        val started = on.copy(startedWith = mapOf(restart.key to "on"))
        assertEquals(ConfigCheck.NEEDS_RESTART, check(started, true, "REV2"))
        assertTrue(waitsForRestart(mapOf(restart.key to "off"), flags()).isEmpty())
    }
}
