package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Test

class BrokenTest {
    private fun report(vararg features: Pair<String, HookStatus>, points: List<PointReport> = emptyList()) =
        Diagnostics("p", null, null, "remote", null, points, features.map { (key, status) -> FeatureReport(key, status) })

    @Test
    fun aFeatureNotApplicableToThisBilibiliIsNotBroken() {
        val diagnostics = report(Features.SPLASH_AD to HookStatus.NotApplicable, Features.TRACE to HookStatus.Active(0))
        assertEquals(emptyList<Broken>(), diagnostics.broken())
    }

    @Test
    fun unhookedAndFailedFeaturesAreBrokenInDeclarationOrderWithTheirCause() {
        val missing = PointReport("p.m()", PointStatus.NotFound("no method"), 0)
        val diagnostics = report(
            Features.UPDATE_CHECK to HookStatus.Failed("boom"),
            Features.SPLASH_AD to HookStatus.Active(3),
            Features.TEEN_POPUP to HookStatus.Unhooked(listOf("p.m()")),
            "gone" to HookStatus.Unhooked(listOf("y")),
            points = listOf(missing, PointReport("q.n()", PointStatus.Installed(Locator.NAME), 4)),
        )
        val expected = listOf(
            Broken(Features.byKey(Features.TEEN_POPUP)!!, Cause.Unhooked(listOf(missing))),
            Broken(Features.byKey(Features.UPDATE_CHECK)!!, Cause.Error("boom")),
        )
        assertEquals(expected, diagnostics.broken())
    }

    @Test
    fun anUnhookedPointMissingFromTheReportCountsAsNotScanned() {
        val diagnostics = report(Features.TEEN_POPUP to HookStatus.Unhooked(listOf("p.m()")))
        assertEquals(Cause.Unhooked(listOf(PointReport("p.m()", PointStatus.Pending, 0))), diagnostics.broken().single().cause)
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
    fun aMissingOptionalPointLeavesTheFeatureWorkingAndStillShowsAsNotFound() {
        val point = splashPoint("loadSplashForShowInner")
        val diagnostics = scanned(listOf(point))
        assertEquals(emptyList<Broken>(), diagnostics.broken())
        assertEquals(notFound, diagnostics.points.single { it.id == point }.status)
    }

    @Test
    fun aMissingRequiredPointBreaksTheFeatureAndNamesOnlyThatPoint() {
        val getter = splashPoint("getSplashList")
        val diagnostics = scanned(listOf(splashPoint("loadSplashForShowInner"), getter))
        assertEquals(listOf(Broken(splash, Cause.Unhooked(listOf(PointReport(getter, notFound, 0))))), diagnostics.broken())
    }

    @Test
    fun withNoSplashPointInstalledTheCauseNamesEveryPoint() {
        val every = Cause.Unhooked(splashPoints.map { PointReport(it, notFound, 0) })
        assertEquals(listOf(Broken(splash, every)), scanned(splashPoints).broken())
    }

    @Test
    fun aSwitchedOffFeatureWithMissingPointsIsNotBroken() {
        assertEquals(emptyList<Broken>(), scanned(splashPoints, splashOn = false).broken())
    }
}
