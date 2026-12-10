package io.github.bilienhancer.app

import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.FeatureReport
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.PointReport
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StoredReportTest {
    private val diagnostics = Diagnostics(
        process = "tv.danmaku.bili",
        host = "9.21.0 (9210300)",
        apk = "/data/app/~~x/tv.danmaku.bili-y/base.apk",
        config = "remote",
        answers = "nonce-1",
        points = listOf(
            PointReport("moss", PointStatus.Installed(Locator.NAME), 12),
            PointReport("a.B.m(int)", PointStatus.NotFound("class a.B\twith a tab\nand a newline"), 0),
        ),
        features = listOf(FeatureReport("splash_ad", HookStatus.Unhooked(listOf("a.B.m(int)")))),
    )
    private val stored = StoredReport(diagnostics, 1_764_700_000_123)

    @Test
    fun roundTrips() {
        assertEquals(stored, StoredReport.decode(stored.encode()))
    }

    @Test
    fun theFirstLineIsTheArrivalTimeAndTheRestIsTheCodec() {
        val lines = stored.encode().split('\n')
        assertEquals("1764700000123", lines.first())
        assertEquals(DiagnosticsCodec.encode(diagnostics), lines.drop(1))
    }

    @Test
    fun anEmptyReportRoundTrips() {
        val empty = StoredReport(Diagnostics("", null, null, "", null, emptyList(), emptyList()), 0)
        assertEquals(empty, StoredReport.decode(empty.encode()))
    }

    @Test
    fun textThatIsNotAStoredReportOfThisVersionIsNull() {
        assertNull(StoredReport.decode(""))
        assertNull(StoredReport.decode("not a time\n${DiagnosticsCodec.HEADER}"))
        assertNull(StoredReport.decode("123"))
        assertNull(StoredReport.decode("123\nbilienhancer-diag/1\ninfo\tprocess\tp"))
        assertNull(StoredReport.decode(stored.encode().lines().drop(1).joinToString("\n")))
    }

    @Test
    fun aDamagedLineLosesOnlyThatLine() {
        val damaged = stored.encode().lines().map { if (it.startsWith("point\tmoss")) "point\tmoss" else it }.joinToString("\n")
        val decoded = StoredReport.decode(damaged)!!
        assertEquals(listOf(diagnostics.points[1]), decoded.diagnostics.points)
        assertEquals(diagnostics.features, decoded.diagnostics.features)
    }

    @Test
    fun aReportPredatesAModuleUpdateOnlyWhenItsHostStartedBeforeIt() {
        val from = { started: Long? -> StoredReport(diagnostics.copy(started = started), 0) }
        assertEquals(true, from(100).predates(200))
        assertEquals(false, from(300).predates(200))
        assertEquals(false, from(null).predates(200))
    }
}
