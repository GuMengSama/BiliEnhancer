package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Test

class BrokenTest {
    private fun report(vararg features: Pair<String, HookStatus>, points: List<PointReport> = emptyList()) =
        Diagnostics("p", null, null, "remote", null, points, features.map { (key, status) -> FeatureReport(key, status) })

    @Test
    fun anUnhookedPointMissingFromTheReportCountsAsNotScanned() {
        val diagnostics = report(Features.TEEN_POPUP to HookStatus.Unhooked(listOf("p.m()")))
        assertEquals(Cause.Unhooked(listOf(PointReport("p.m()", PointStatus.Pending, 0))), diagnostics.broken().single().cause)
    }

    private val splash = Features.byKey(Features.SPLASH_AD)!!
    private val notFound = PointStatus.NotFound("gone")

    private fun splashPoint(method: String) = splash.rules.filterIsInstance<Rule.Method>().first { it.target.name == method }.point

    /** What the host reports for the real features when the points in [missing] are not installed. */
    private fun scanned(missing: List<String>): Diagnostics {
        val statuses = Features.all.flatMap { feature -> feature.rules.map { it.point } }.distinct()
            .associateWith { if (it in missing) notFound else PointStatus.Installed(Locator.NAME) }
        val config = Config(Features.all).also { it.reload(flags(Features.SPLASH_AD to true)) }
        val router = Router(Features.all, config, RecordingLogger())
        return Diagnostics("p", null, null, "remote", null, statuses.map { (id, s) -> PointReport(id, s, 0) }, router.featureStatuses(statuses))
    }

    @Test
    fun aMissingRequiredPointBreaksTheFeatureAndNamesOnlyThatPoint() {
        val getter = splashPoint("getSplashList")
        val diagnostics = scanned(listOf(splashPoint("loadSplashForShowInner"), getter))
        assertEquals(listOf(Broken(splash, Cause.Unhooked(listOf(PointReport(getter, notFound, 0))))), diagnostics.broken())
    }
}
