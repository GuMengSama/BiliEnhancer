package io.github.bilipure.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsCodecTest {
    private val sample = Diagnostics(
        process = "tv.danmaku.bili",
        host = "9.21.0 (9210300)",
        config = "defaults (UnsupportedOperationException: no remote)",
        answers = "0b7c6d6e-1111-4222-8333-944455556666",
        points = listOf(
            PointReport("moss", PointStatus.Installed, 42),
            PointReport("rest", PointStatus.NotFound("method success(Object, Response)"), 0),
            PointReport("kotlinx", PointStatus.InstallFailed("IllegalStateException: a\tb\nc %41"), Long.MAX_VALUE),
            PointReport("a.B\$C.m(int,java.lang.String)", PointStatus.Pending, 0),
        ),
        features = listOf(
            FeatureReport("trace", HookStatus.Off),
            FeatureReport("splash", HookStatus.Active(7)),
            FeatureReport("hooks", HookStatus.Unhooked(listOf("moss", "a.B\$C.m(int,java.lang.String)"))),
            FeatureReport("nothing", HookStatus.Unhooked(emptyList())),
            FeatureReport("pop", HookStatus.Failed("IllegalStateException: boom\r\n%25 \t end")),
        ),
    )

    @Test
    fun roundTrips() {
        assertEquals(sample, DiagnosticsCodec.decode(DiagnosticsCodec.encode(sample)))
    }

    @Test
    fun roundTripsEmpty() {
        val empty = Diagnostics("", null, "", null, emptyList(), emptyList())
        assertEquals(empty, DiagnosticsCodec.decode(DiagnosticsCodec.encode(empty)))
    }

    @Test
    fun everyKindOfPointStatusHasItsOwnLine() {
        val lines = DiagnosticsCodec.encode(sample).filter { it.startsWith("point\t") }
        assertEquals(
            listOf("installed", "notfound", "installfailed", "pending"),
            lines.map { it.split('\t')[2] },
        )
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
        assertNull(DiagnosticsCodec.decode(listOf("bilipure-diag/1")))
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
                "point\tmoss\tinstalled\t\tNaN",
                "point\tmoss\tinstalled\t\t1\textra",
                "point\tgood\tnotfound\tno such class\t3",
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
        val decoded = DiagnosticsCodec.decode(listOf(DiagnosticsCodec.HEADER, "info\thost\t1", "info\thost\t2", "info\tanswers\tn"))!!
        assertEquals("2", decoded.host)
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
        lines.add("point\tlong\tnotfound\t$long\t0")
        lines.add("point\tmedium\tnotfound\t$medium\t0")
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
        val d = Diagnostics("p%", "h%", "c%2", "a%", emptyList(), emptyList())
        assertEquals(d, DiagnosticsCodec.decode(DiagnosticsCodec.encode(d)))
    }

    @Test
    fun anUnhookedFeatureNamesNoEmptyPointsWhateverTheSpacing() {
        val decoded = DiagnosticsCodec.decode(listOf(DiagnosticsCodec.HEADER, "feature\tf\tunhooked\t  a  b "))!!
        assertEquals(HookStatus.Unhooked(listOf("a", "b")), decoded.features.single().status)
    }
}
