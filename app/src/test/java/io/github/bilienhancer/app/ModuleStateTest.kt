package io.github.bilienhancer.app

import io.github.bilienhancer.core.Broken
import io.github.bilienhancer.core.Cause
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.FeatureReport
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.PointReport
import io.github.bilienhancer.core.PointStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ModuleStateTest {
    private val connected = Link.Connected(FrameworkInfo("LSPosed", "2.2.1", 102), emptyMap())

    private fun report(vararg features: Pair<String, HookStatus>, points: List<PointReport> = emptyList()) =
        Diagnostics("p", null, null, "remote", null, points, features.map { (key, status) -> FeatureReport(key, status) })

    @Test
    fun withoutAFrameworkTheModuleIsInactiveWhateverTheLastReportSaid() {
        assertEquals(ModuleState.Inactive, ModuleState.of(Link.Disconnected, null))
        assertEquals(ModuleState.Inactive, ModuleState.of(Link.Disconnected, report(Features.SPLASH_AD to HookStatus.Active(1))))
    }

    @Test
    fun aFrameworkWithoutAReportIsWaiting() {
        assertEquals(ModuleState.Waiting, ModuleState.of(connected, null))
    }

    @Test
    fun activeAndSwitchedOffFeaturesAreWorking() {
        val state = ModuleState.of(connected, report(Features.SPLASH_AD to HookStatus.Active(0), Features.TRACE to HookStatus.Off))
        assertEquals(ModuleState.Working, state)
    }

    @Test
    fun aBrokenFeatureMakesTheModuleDegraded() {
        val missing = PointReport("p.m()", PointStatus.NotFound("no method"), 0)
        val state = ModuleState.of(
            connected,
            report(
                Features.SPLASH_AD to HookStatus.Active(3),
                Features.TEEN_POPUP to HookStatus.Unhooked(listOf("p.m()")),
                Features.UPDATE_CHECK to HookStatus.Failed("boom"),
                points = listOf(missing),
            ),
        )
        val expected = listOf(
            Broken(Features.byKey(Features.TEEN_POPUP)!!, Cause.Unhooked(listOf(missing))),
            Broken(Features.byKey(Features.UPDATE_CHECK)!!, Cause.Error("boom")),
        )
        assertEquals(ModuleState.Degraded(expected), state)
    }

    @Test
    fun aHookPointNoEnabledFeatureNeedsLeavesTheModuleWorking() {
        val state = ModuleState.of(
            connected,
            report(Features.TEEN_POPUP to HookStatus.Off, points = listOf(PointReport("moss", PointStatus.NotFound("x"), 0))),
        )
        assertEquals(ModuleState.Working, state)
    }
}
