package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Test

class BrokenTest {
    private val web = "tv.danmaku.bili:web"
    private val point = PointReport("a.B.n()", PointStatus.NotFound("gone"), 0)
    private val unhooked = HookStatus.Unhooked(listOf(point.id))

    private fun broken(own: HookStatus, there: HookStatus, here: PointReport = point, missing: PointReport = point) = Diagnostics(
        "tv.danmaku.bili", null, null, "remote", null, listOf(here), listOf(FeatureReport(Features.REWARD_AD, own)),
        elsewhere = listOf(ProcessFaults(web, listOf(missing), listOf(FeatureReport(Features.REWARD_AD, there)))),
    ).broken().map { it.feature.key to it.faults }

    @Test
    fun aFeatureThatBreaksInAnotherProcessIsBrokenOnceWithTheProcessNamed() {
        val error = HookStatus.Failed("boom")
        val there = Fault(Cause.Error("boom"), web)
        assertEquals(listOf(Features.REWARD_AD to listOf(there)), broken(HookStatus.Active(3), error))
        assertEquals(listOf(Features.REWARD_AD to listOf(Fault(Cause.Unhooked(listOf(point))), there)), broken(unhooked, error))
        assertEquals("the same APK misses the same point", listOf(Features.REWARD_AD to listOf(Fault(Cause.Unhooked(listOf(point))))), broken(unhooked, unhooked))
        assertEquals("switched off since", emptyList<Any>(), broken(HookStatus.Off, error))
    }

    @Test
    fun aPointTheScanFoundIsNotMissingForAProcessThatDiedBeforeTheScanEnded() {
        val found = point.copy(status = PointStatus.Installed(Locator.FINGERPRINT))
        assertEquals(emptyList<Any>(), broken(HookStatus.Active(1), unhooked, here = found))
        assertEquals("found by its name, so no scan was needed", 1, broken(HookStatus.Active(1), unhooked, here = point.copy(status = PointStatus.Installed(Locator.NAME))).size)
        assertEquals("missed after the scan too", 1, broken(HookStatus.Active(1), unhooked, here = found, missing = point.copy(status = PointStatus.NotFound("gone", scanned = true))).size)
        assertEquals("nothing says it was found", listOf(Features.REWARD_AD to listOf(Fault(Cause.Unhooked(listOf(point)), web))), broken(HookStatus.Active(1), unhooked))
    }
}
