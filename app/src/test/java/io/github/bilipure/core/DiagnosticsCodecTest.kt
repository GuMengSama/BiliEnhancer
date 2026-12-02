package io.github.bilipure.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsCodecTest {
    private val sample = Diagnostics(
        process = "tv.danmaku.bili",
        config = "defaults (UnsupportedOperationException: no remote)",
        adapters = listOf(
            AdapterReport("moss", AdapterStatus.Installed, 42),
            AdapterReport("rest", AdapterStatus.Missing("method success(Object, Response)"), 0),
            AdapterReport("kotlinx", AdapterStatus.Failed("NoSuchMethodException: a\tb\nc %41"), Long.MAX_VALUE),
        ),
        features = listOf(
            FeatureReport("trace", HookStatus.Off),
            FeatureReport("splash", HookStatus.Active(7)),
            FeatureReport("dyn", HookStatus.Missing("moss: class GrpcEngine")),
            FeatureReport("pop", HookStatus.Failed("IllegalStateException: boom\r\n%25 \t end")),
        ),
    )

    @Test
    fun roundTrips() {
        assertEquals(sample, DiagnosticsCodec.decode(DiagnosticsCodec.encode(sample)))
    }

    @Test
    fun roundTripsEmpty() {
        val empty = Diagnostics("", "", emptyList(), emptyList())
        assertEquals(empty, DiagnosticsCodec.decode(DiagnosticsCodec.encode(empty)))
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
        assertNull(DiagnosticsCodec.decode(listOf("adapter\tmoss\tinstalled\t\t1")))
        assertNull(DiagnosticsCodec.decode(listOf("other/9")))
    }

    @Test
    fun skipsMalformedLinesAndKeepsTheRest() {
        val decoded = DiagnosticsCodec.decode(
            listOf(
                DiagnosticsCodec.HEADER,
                null,
                "",
                "garbage",
                "adapter\tmoss\tinstalled",
                "adapter\tmoss\tunknown-state\t\t1",
                "adapter\tmoss\tinstalled\t\tNaN",
                "feature\tx\tactive\tNaN",
                "feature\tx\tweird\t",
                "info\tprocess",
                "x\ty\tz",
                "feature\tgood\tactive\t3",
            ),
        )!!
        assertEquals(emptyList<AdapterReport>(), decoded.adapters)
        assertEquals(listOf(FeatureReport("good", HookStatus.Active(3))), decoded.features)
    }

    @Test
    fun boundsLinesFieldsAndLineCount() {
        val long = "a".repeat(DiagnosticsCodec.MAX_LINE_LENGTH + 1)
        val medium = "b".repeat(DiagnosticsCodec.MAX_FIELD_LENGTH + 500)
        val lines = ArrayList<String?>()
        lines.add(DiagnosticsCodec.HEADER)
        lines.add("feature\tlong\tfailed\t$long")
        lines.add("feature\tmedium\tfailed\t$medium")
        repeat(DiagnosticsCodec.MAX_LINES * 2) { lines.add("feature\tf$it\toff\t") }
        val decoded = DiagnosticsCodec.decode(lines)!!
        assertEquals(DiagnosticsCodec.MAX_LINES - 1, decoded.features.size)
        assertEquals("medium", decoded.features[0].key)
        assertEquals(
            HookStatus.Failed("b".repeat(DiagnosticsCodec.MAX_FIELD_LENGTH)),
            decoded.features[0].status,
        )
    }

    @Test
    fun trailingPercentIsKeptLiterally() {
        val d = Diagnostics("p%", "c%2", emptyList(), emptyList())
        assertEquals(d, DiagnosticsCodec.decode(DiagnosticsCodec.encode(d)))
    }
}
