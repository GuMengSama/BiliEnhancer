package io.github.bilienhancer.app

import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.Location
import io.github.bilienhancer.core.Locations
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointReport
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.foundAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocationPlanTest {
    private val apk = "/data/app/x/base.apk"
    private val moduleApk = "/data/app/m/base.apk"
    private val fingerprinted = setOf("a", "b", "c")

    private fun report(vararg points: Pair<String, PointStatus>, apk: String? = this.apk) =
        Diagnostics("tv.danmaku.bili", null, apk, "remote", null, points.map { PointReport(it.first, it.second, 0) }, emptyList())

    private val missing = PointStatus.NotFound("class gone")

    @Test
    fun aScanOfThisApkAndModuleAlreadyAnswersItsPointsWhateverTheAnswer() {
        val stored = Locations(apk, moduleApk, mapOf("a" to Location.Missed("0 matches"), "b" to foundAt("La;->b()V")))
        val plan = LocationPlan.of(report("a" to missing, "b" to missing, "c" to missing), stored, moduleApk, fingerprinted)!!
        assertEquals(setOf("c"), plan.wanted)
        assertNull(LocationPlan.of(report("a" to missing, "b" to missing), stored, moduleApk, fingerprinted))
    }

    @Test
    fun onlyAPersonAskingAgainGetsTheAnswersOfABrokenScanScannedAgain() {
        val broken = mapOf("a" to Location.Missed("scan crashed"), "b" to Location.Missed("query failed: IllegalStateException: x"))
        val stored = Locations(apk, moduleApk, broken + ("c" to Location.Missed("0 matches")))
        val report = report("a" to missing, "b" to missing, "c" to missing)
        assertNull(LocationPlan.of(report, stored, moduleApk, fingerprinted))
        assertEquals(setOf("a", "b"), LocationPlan.of(report, stored.withoutFailures(), moduleApk, fingerprinted)!!.wanted)
    }

    @Test
    fun partialScanAfterUpgradeKeepsVerifiedMappingsForLaterSubprocesses() {
        val found = foundAt("La;->a()V")
        val old = Locations(apk, "old", mapOf("a" to found, "b" to Location.Missed("old"), "c" to found))
        val current = report("a" to PointStatus.Installed(Locator.FINGERPRINT), "b" to missing)
        val plan = LocationPlan.of(current, old, moduleApk, fingerprinted)!!
        assertEquals(setOf("b"), plan.wanted)
        assertEquals(mapOf("a" to found, "b" to found), plan.result(mapOf("b" to found)).points)
    }

    @Test
    fun aScanOfAnotherApkOrAnotherModuleAnswersNothing() {
        val points = mapOf("a" to foundAt("La;->a()V"))
        assertEquals(setOf("a"), LocationPlan.of(report("a" to missing), Locations("/data/app/old/base.apk", moduleApk, points), moduleApk, fingerprinted)!!.wanted)
        assertEquals(setOf("a"), LocationPlan.of(report("a" to missing), Locations(apk, "/data/app/old-moduleApk/base.apk", points), moduleApk, fingerprinted)!!.wanted)
    }
}
