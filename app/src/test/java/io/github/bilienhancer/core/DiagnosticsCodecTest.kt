package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsCodecTest {
    private val sample = Diagnostics(
        process = "tv.danmaku.bili",
        host = "9.21.0 (9210300)",
        apk = "/data/app/~~x/tv.danmaku.bili-y/base.apk",
        config = "defaults (UnsupportedOperationException: no remote)",
        answers = "0b7c6d6e-1111-4222-8333-944455556666",
        points = listOf(
            PointReport("moss", PointStatus.Installed(Locator.NAME), 42),
            PointReport("a.B.n()", PointStatus.Installed(Locator.FINGERPRINT), 3),
            PointReport("rest", PointStatus.NotFound("method success(Object, Response)"), 0),
            PointReport("kotlinx", PointStatus.InstallFailed("IllegalStateException: a\tb\nc %41", Locator.FINGERPRINT), Long.MAX_VALUE),
            PointReport("a.B\$C.m(int,java.lang.String)", PointStatus.Pending, 0),
        ),
        features = listOf(
            FeatureReport("trace", HookStatus.Off),
            FeatureReport("splash", HookStatus.Active(7)),
            FeatureReport("hooks", HookStatus.Unhooked(listOf("moss", "a.B\$C.m(int,java.lang.String)"))),
            FeatureReport("nothing", HookStatus.Unhooked(emptyList())),
            FeatureReport("pop", HookStatus.Failed("IllegalStateException: boom\r\n%25 \t end")),
            FeatureReport("later", HookStatus.NotApplicable),
        ),
        started = 1_796_891_962_124,
    )

    @Test
    fun roundTrips() {
        assertEquals(sample, DiagnosticsCodec.decode(DiagnosticsCodec.encode(sample)))
    }

    @Test
    fun roundTripsEmpty() {
        val empty = Diagnostics("", null, null, "", null, emptyList(), emptyList())
        assertEquals(empty, DiagnosticsCodec.decode(DiagnosticsCodec.encode(empty)))
    }

    @Test
    fun everyKindOfPointStatusHasItsOwnLine() {
        val lines = DiagnosticsCodec.encode(sample).filter { it.startsWith("point\t") }
        assertEquals(
            listOf("installed", "installed", "notfound", "installfailed", "pending"),
            lines.map { it.split('\t')[2] },
        )
    }

    @Test
    fun anInstalledOrFailedPointCarriesHowItWasLocated() {
        val lines = DiagnosticsCodec.encode(sample).filter { it.startsWith("point\t") }.map { it.split('\t') }
        assertEquals(listOf("NAME", "FINGERPRINT", "", "FINGERPRINT", ""), lines.map { it[5] })
    }

    @Test
    fun aLocatedPointWithoutAKnownLocatorIsDropped() {
        val decoded = DiagnosticsCodec.decode(
            listOf(
                DiagnosticsCodec.HEADER,
                "point\ta\tinstalled\t\t1\t",
                "point\tb\tinstalled\t\t1\tMAGIC",
                "point\tc\tinstallfailed\twhy\t1\t",
                "point\td\tinstalled\t\t1\tNAME",
            ),
        )!!
        assertEquals(listOf(PointReport("d", PointStatus.Installed(Locator.NAME), 1)), decoded.points)
    }

    @Test
    fun encodedLinesNeverContainRawNewlines() {
        for (line in DiagnosticsCodec.encode(sample)) {
            assertTrue(line, '\n' !in line && '\r' !in line)
        }
    }

    @Test
    fun rejectsMissingOrForeignHeader() {
        assertNull(DiagnosticsCodec.decode(null))
        assertNull(DiagnosticsCodec.decode(emptyList()))
        assertNull(DiagnosticsCodec.decode(listOf("point\tmoss\tinstalled\t\t1")))
        assertNull(DiagnosticsCodec.decode(listOf("other/9")))
        assertNull(DiagnosticsCodec.decode(listOf("bilienhancer-diag/1")))
        assertNull(DiagnosticsCodec.decode(listOf("bilienhancer-diag/2")))
    }

    @Test
    fun skipsMalformedLinesAndKeepsTheRest() {
        val decoded = DiagnosticsCodec.decode(
            listOf(
                DiagnosticsCodec.HEADER,
                null,
                "",
                "garbage",
                "point\tmoss\tinstalled",
                "point\tmoss\tunknown-state\t\t1",
                "point\tmoss\tinstalled\t\tNaN\tNAME",
                "point\tmoss\tinstalled\t\t1\tNAME\textra",
                "point\tgood\tnotfound\tno such class\t3\t",
                "feature\tx\tactive\tNaN",
                "feature\tx\tweird\t",
                "feature\tx\tmissing\tmoss: gone",
                "info\tprocess",
                "info\tunknown\tvalue",
                "x\ty\tz",
                "feature\tgood\tactive\t3",
            ),
        )!!
        assertEquals(listOf(PointReport("good", PointStatus.NotFound("no such class"), 3)), decoded.points)
        assertEquals(listOf(FeatureReport("good", HookStatus.Active(3))), decoded.features)
        assertEquals("", decoded.process)
    }

    @Test
    fun theLastValueOfAnInfoKeyWins() {
        val decoded = DiagnosticsCodec.decode(listOf(DiagnosticsCodec.HEADER, "info\thost\t1", "info\thost\t2", "info\tanswers\tn", "info\tapk\t/a", "info\tapk\t/b"))!!
        assertEquals("2", decoded.host)
        assertEquals("/b", decoded.apk)
        assertEquals("n", decoded.answers)
    }

    @Test
    fun boundsLinesFieldsAndLineCount() {
        val long = "a".repeat(DiagnosticsCodec.MAX_LINE_LENGTH + 1)
        val medium = "b".repeat(DiagnosticsCodec.MAX_FIELD_LENGTH + 500)
        val lines = ArrayList<String?>()
        lines.add(DiagnosticsCodec.HEADER)
        lines.add("feature\tlong\tfailed\t$long")
        lines.add("feature\tmedium\tfailed\t$medium")
        lines.add("point\tlong\tnotfound\t$long\t0\t")
        lines.add("point\tmedium\tnotfound\t$medium\t0\t")
        repeat(DiagnosticsCodec.MAX_LINES * 2) { lines.add("feature\tf$it\toff\t") }
        val decoded = DiagnosticsCodec.decode(lines)!!
        assertEquals(DiagnosticsCodec.MAX_LINES - 3, decoded.features.size)
        assertEquals("medium", decoded.features[0].key)
        assertEquals(
            HookStatus.Failed("b".repeat(DiagnosticsCodec.MAX_FIELD_LENGTH)),
            decoded.features[0].status,
        )
        assertEquals(
            listOf(PointReport("medium", PointStatus.NotFound("b".repeat(DiagnosticsCodec.MAX_FIELD_LENGTH)), 0)),
            decoded.points,
        )
    }

    @Test
    fun trailingPercentIsKeptLiterally() {
        val d = Diagnostics("p%", "h%", "/a%", "c%2", "a%", emptyList(), emptyList())
        assertEquals(d, DiagnosticsCodec.decode(DiagnosticsCodec.encode(d)))
    }

    @Test
    fun anUnhookedFeatureNamesNoEmptyPointsWhateverTheSpacing() {
        val decoded = DiagnosticsCodec.decode(listOf(DiagnosticsCodec.HEADER, "feature\tf\tunhooked\t  a  b "))!!
        assertEquals(HookStatus.Unhooked(listOf("a", "b")), decoded.features.single().status)
    }
}
