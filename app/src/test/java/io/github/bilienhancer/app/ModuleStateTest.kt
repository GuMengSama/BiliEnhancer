package io.github.bilienhancer.app

import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.FeatureReport
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointReport
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.Router
import io.github.bilienhancer.core.Rule
import io.github.bilienhancer.core.flags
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
    fun aFeatureNotApplicableToThisBilibiliLeavesTheModuleWorking() {
        val diagnostics = report(Features.SPLASH_AD to HookStatus.NotApplicable, Features.TRACE to HookStatus.Active(0))
        assertEquals(ModuleState.Working, ModuleState.of(connected, diagnostics))
        assertEquals(emptyList<Broken>(), ModuleState.broken(diagnostics))
    }

    @Test
    fun aMissingHookPointThatNoEnabledFeatureNeedsLeavesTheModuleWorking() {
        val state = ModuleState.of(
            connected,
            report(Features.TEEN_POPUP to HookStatus.Off, points = listOf(PointReport("moss", PointStatus.NotFound("x"), 0))),
        )
        assertEquals(ModuleState.Working, state)
    }

    @Test
    fun unhookedAndFailedFeaturesAreBrokenInDeclarationOrderWithTheirCause() {
        val missing = PointReport("p.m()", PointStatus.NotFound("no method"), 0)
        val state = ModuleState.of(
            connected,
            report(
                Features.UPDATE_CHECK to HookStatus.Failed("boom"),
                Features.SPLASH_AD to HookStatus.Active(3),
                Features.TEEN_POPUP to HookStatus.Unhooked(listOf("p.m()")),
                "gone" to HookStatus.Unhooked(listOf("y")),
                points = listOf(missing, PointReport("q.n()", PointStatus.Installed(Locator.NAME), 4)),
            ),
        )
        val expected = listOf(
            Broken(Features.byKey(Features.TEEN_POPUP)!!, Cause.Unhooked(listOf(missing))),
            Broken(Features.byKey(Features.UPDATE_CHECK)!!, Cause.Error("boom")),
        )
        assertEquals(ModuleState.Degraded(expected), state)
    }

    @Test
    fun anUnhookedPointMissingFromTheReportCountsAsNotScanned() {
        val state = ModuleState.of(connected, report(Features.TEEN_POPUP to HookStatus.Unhooked(listOf("p.m()"))))
        val cause = (state as ModuleState.Degraded).broken.single().cause
        assertEquals(Cause.Unhooked(listOf(PointReport("p.m()", PointStatus.Pending, 0))), cause)
    }

    private val splash = Features.byKey(Features.SPLASH_AD)!!
    private val splashPoints = splash.rules.map { it.point }.distinct()
    private val notFound = PointStatus.NotFound("gone")

    private fun splashPoint(method: String) = splash.rules.filterIsInstance<Rule.Method>().first { it.target.name == method }.point

    /** What the host reports for the real features when the points in [missing] are not installed. */
    private fun scanned(missing: List<String>, splashOn: Boolean = true): Diagnostics {
        val statuses = Features.all.flatMap { feature -> feature.rules.map { it.point } }.distinct()
            .associateWith { if (it in missing) notFound else PointStatus.Installed(Locator.NAME) }
        val config = Config(Features.all).also { it.reload(flags(Features.SPLASH_AD to splashOn)) }
        val router = Router(Features.all, config, RecordingLogger())
        return Diagnostics("p", null, null, "remote", null, statuses.map { (id, s) -> PointReport(id, s, 0) }, router.featureStatuses(statuses))
    }

    @Test
    fun aMissingOptionalPointLeavesTheModuleWorkingAndStillShowsAsNotFound() {
        val point = splashPoint("loadSplashForShowInner")
        val diagnostics = scanned(listOf(point))
        assertEquals(ModuleState.Working, ModuleState.of(connected, diagnostics))
        assertEquals(notFound, diagnostics.points.single { it.id == point }.status)
    }

    @Test
    fun aMissingRequiredPointBreaksTheFeatureAndNamesOnlyThatPoint() {
        val getter = splashPoint("getSplashList")
        val state = ModuleState.of(connected, scanned(listOf(splashPoint("loadSplashForShowInner"), getter)))
        assertEquals(ModuleState.Degraded(listOf(Broken(splash, Cause.Unhooked(listOf(PointReport(getter, notFound, 0)))))), state)
    }

    @Test
    fun withNoSplashPointInstalledTheCauseNamesEveryPoint() {
        val state = ModuleState.of(connected, scanned(splashPoints))
        val every = Cause.Unhooked(splashPoints.map { PointReport(it, notFound, 0) })
        assertEquals(ModuleState.Degraded(listOf(Broken(splash, every))), state)
    }

    @Test
    fun aSwitchedOffFeatureWithMissingPointsIsNotBroken() {
        val diagnostics = scanned(splashPoints, splashOn = false)
        assertEquals(emptyList<Broken>(), ModuleState.broken(diagnostics))
        assertEquals(ModuleState.Working, ModuleState.of(connected, diagnostics))
    }
}
