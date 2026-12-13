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
}
