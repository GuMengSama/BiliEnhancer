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
    private val installed = PointStatus.Installed(Locator.NAME)

    @Test
    fun wantsTheFingerprintedPointsTheHostCouldNotFindByName() {
        val plan = LocationPlan.of(report("a" to missing, "b" to installed, "c" to missing, "rest" to missing), null, moduleApk, fingerprinted)!!
        assertEquals(setOf("a", "c"), plan.wanted)
        assertEquals(apk, plan.apk)
    }

    @Test
    fun wantsNothingWhenEveryPointIsInstalledOrNoneCanBeFingerprinted() {
        assertNull(LocationPlan.of(report("a" to installed, "b" to PointStatus.InstallFailed("no", Locator.NAME), "c" to PointStatus.Pending), null, moduleApk, fingerprinted))
        assertNull(LocationPlan.of(report("rest" to missing), null, moduleApk, fingerprinted))
    }

    @Test
    fun wantsNothingFromAHostThatDidNotSayWhichApk() {
        assertNull(LocationPlan.of(report("a" to missing, apk = null), null, moduleApk, fingerprinted))
    }

    @Test
    fun aScanOfThisApkAndModuleAlreadyAnswersItsPointsWhateverTheAnswer() {
        val stored = Locations(apk, moduleApk, mapOf("a" to Location.Missed("0 matches"), "b" to foundAt("La;->b()V")))
        val plan = LocationPlan.of(report("a" to missing, "b" to missing, "c" to missing), stored, moduleApk, fingerprinted)!!
        assertEquals(setOf("c"), plan.wanted)
        assertNull(LocationPlan.of(report("a" to missing, "b" to missing), stored, moduleApk, fingerprinted))
    }

    @Test
    fun aScanOfAnotherApkOrAnotherModuleAnswersNothing() {
        val points = mapOf("a" to foundAt("La;->a()V"))
        assertEquals(setOf("a"), LocationPlan.of(report("a" to missing), Locations("/data/app/old/base.apk", moduleApk, points), moduleApk, fingerprinted)!!.wanted)
        assertEquals(setOf("a"), LocationPlan.of(report("a" to missing), Locations(apk, "/data/app/old-moduleApk/base.apk", points), moduleApk, fingerprinted)!!.wanted)
    }

    @Test
    fun theResultJoinsTheEarlierAnswersOfTheSameApkAndModule() {
        val stored = Locations(apk, moduleApk, mapOf("b" to foundAt("La;->b()V")))
        val plan = LocationPlan.of(report("a" to missing), stored, moduleApk, fingerprinted)!!
        assertEquals(
            Locations(apk, moduleApk, mapOf("b" to foundAt("La;->b()V"), "a" to foundAt("La;->a()V"))),
            plan.result(mapOf("a" to foundAt("La;->a()V"))),
        )
    }

    @Test
    fun theResultForAnotherApkStartsOver() {
        val stored = Locations("/data/app/old/base.apk", moduleApk, mapOf("b" to foundAt("La;->b()V")))
        val plan = LocationPlan.of(report("a" to missing), stored, moduleApk, fingerprinted)!!
        assertEquals(Locations(apk, moduleApk, mapOf("a" to Location.Missed("0 matches"))), plan.result(mapOf("a" to Location.Missed("0 matches"))))
    }

    @Test
    fun aScanIsKeyedByTheApkAndTheModuleItRunsFor() {
        val one = LocationPlan.of(report("a" to missing), null, moduleApk, fingerprinted)!!
        assertEquals(one.markerKey, LocationPlan.of(report("a" to missing), null, moduleApk, fingerprinted)!!.markerKey)
        assertEquals(false, one.markerKey == LocationPlan.of(report("a" to missing), null, "$moduleApk.2", fingerprinted)!!.markerKey)
        assertEquals(false, one.markerKey == LocationPlan.of(report("a" to missing, apk = "/other.apk"), null, moduleApk, fingerprinted)!!.markerKey)
    }
}
