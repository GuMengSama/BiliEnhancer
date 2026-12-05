package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationsCodecTest {
    private val sample = Locations(
        apk = "/data/app/~~x==/tv.danmaku.bili-y==/base.apk",
        moduleApk = "/data/app/~~z==/io.github.bilienhancer-w==/base.apk",
        points = linkedMapOf(
            "moss" to foundAt("Lkntr/base/moss/ignet/impl/grpc/GrpcEngine;->a(Laiz0;Lbhz0;[BLbnt0;Lqhz0;)V"),
            "a.B.m(int)" to Location.Missed("2 matches: La/B;->x()V, La/B;->y()V"),
            "odd" to Location.Missed("tab\there, newline\nthere, percent %41"),
        ),
    )

    @Test
    fun roundTrips() {
        assertEquals(sample, LocationsCodec.decode(LocationsCodec.encode(sample)))
    }

    @Test
    fun roundTripsWithoutPoints() {
        val empty = sample.copy(points = emptyMap())
        assertEquals(empty, LocationsCodec.decode(LocationsCodec.encode(empty)))
    }

    @Test
    fun aMapKeepsItsOrder() {
        assertEquals(sample.points.keys.toList(), LocationsCodec.decode(LocationsCodec.encode(sample))!!.points.keys.toList())
    }

    @Test
    fun nothingThatIsNotOurTextDecodes() {
        assertNull(LocationsCodec.decode(null))
        assertNull(LocationsCodec.decode(""))
        assertNull(LocationsCodec.decode("garbage"))
        assertNull(LocationsCodec.decode("bilienhancer-locations/0\napk\ta\nmodule\tb"))
        assertNull(LocationsCodec.decode(LocationsCodec.encode(sample).lines().drop(1).joinToString("\n")))
    }

    @Test
    fun aScanThatNamesNoApkOrNoModuleDoesNotDecode() {
        assertNull(LocationsCodec.decode("${LocationsCodec.HEADER}\nmodule\tb\nfound\tmoss\tLa;->b()V"))
        assertNull(LocationsCodec.decode("${LocationsCodec.HEADER}\napk\ta\nfound\tmoss\tLa;->b()V"))
        assertNull(LocationsCodec.decode("${LocationsCodec.HEADER}\napk\t\nmodule\tb"))
    }

    @Test
    fun malformedLinesAreSkippedAndTheRestIsKept() {
        val decoded = LocationsCodec.decode(
            listOf(
                LocationsCodec.HEADER,
                "",
                "garbage",
                "apk\ta",
                "apk",
                "apk\tx\ty",
                "module\tb",
                "found\tmoss",
                "found\tmoss\td\textra",
                "missed\tonly",
                "unknown\tx\ty",
                "found\tgood\tLa;->b()V",
                "missed\tbad\t0 matches",
            ).joinToString("\n"),
        )!!
        assertEquals("a", decoded.apk)
        assertEquals(mapOf("good" to foundAt("La;->b()V"), "bad" to Location.Missed("0 matches")), decoded.points)
    }

    @Test
    fun aFoundDescriptorThatDoesNotParseIsAMissedWithItsTextAndTheRestIsKept() {
        val decoded = LocationsCodec.decode(
            listOf(
                LocationsCodec.HEADER,
                "apk\ta",
                "module\tb",
                "found\tnot\tnot a descriptor",
                "found\tbracket\tLa/B;->m(L[Ljava/lang/String;)V",
                "found\tnoreturn\tLa/B;->m()",
                "found\tgood\tLa/B;->m()V",
            ).joinToString("\n"),
        )!!
        assertEquals(
            mapOf(
                "not" to Location.Missed("malformed descriptor not a descriptor"),
                "bracket" to Location.Missed("malformed descriptor La/B;->m(L[Ljava/lang/String;)V"),
                "noreturn" to Location.Missed("malformed descriptor La/B;->m()"),
                "good" to foundAt("La/B;->m()V"),
            ),
            decoded.points,
        )
    }

    @Test
    fun aFoundIsStoredAsItsDescriptor() {
        val locations = Locations("/a.apk", "/m.apk", mapOf("p" to foundAt("La/B;->m(I)Ljava/lang/String;")))
        assertEquals("${LocationsCodec.HEADER}\napk\t/a.apk\nmodule\t/m.apk\nfound\tp\tLa/B;->m(I)Ljava/lang/String;", LocationsCodec.encode(locations))
    }

    @Test
    fun theLastLineOfAPointWins() {
        val decoded = LocationsCodec.decode("${LocationsCodec.HEADER}\napk\ta\nmodule\tb\nfound\tp\tLa;->b()V\nmissed\tp\tgone")!!
        assertEquals(mapOf("p" to Location.Missed("gone")), decoded.points)
    }

    @Test
    fun boundsLinesFieldsAndLineCount() {
        val long = "a".repeat(LocationsCodec.MAX_LINE_LENGTH + 1)
        val medium = "b".repeat(LocationsCodec.MAX_FIELD_LENGTH + 500)
        val lines = arrayListOf(LocationsCodec.HEADER, "apk\t$medium", "module\tm", "found\tlong\t$long", "missed\tmedium\t$medium")
        repeat(LocationsCodec.MAX_LINES * 2) { lines.add("missed\tp$it\tx") }
        val decoded = LocationsCodec.decode(lines.joinToString("\n"))!!
        assertEquals("b".repeat(LocationsCodec.MAX_FIELD_LENGTH), decoded.apk)
        assertTrue(decoded.points.size <= LocationsCodec.MAX_LINES)
        assertEquals(Location.Missed("b".repeat(LocationsCodec.MAX_FIELD_LENGTH)), decoded.points["medium"])
        assertNull(decoded.points["long"])
        assertNull(decoded.points["p${LocationsCodec.MAX_LINES}"])
    }

    @Test
    fun theEncodedTextHasNoRawTabOrNewlineInsideAField() {
        for (line in LocationsCodec.encode(sample).lines()) {
            assertTrue(line, '\r' !in line)
        }
        assertEquals(3 + sample.points.size, LocationsCodec.encode(sample).lines().size)
    }
}
