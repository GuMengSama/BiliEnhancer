package io.github.bilienhancer.core

import io.github.bilienhancer.core.SegmentCategory.FILLER
import io.github.bilienhancer.core.SegmentCategory.INTERACTION
import io.github.bilienhancer.core.SegmentCategory.INTRO
import io.github.bilienhancer.core.SegmentCategory.OUTRO
import io.github.bilienhancer.core.SegmentCategory.PREVIEW
import io.github.bilienhancer.core.SegmentCategory.SPONSOR
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val TARGET = "BV1Yo3sz6EbG"
private const val PRIMARY = "https://bsb.prts.cc"
private const val TARGET_AID = 114782732553975L
private const val TARGET_CID = 30808542485L

class BvidTest {
    @Test
    fun mapsKnownAidsToTheirBvids() {
        assertEquals("BV17x411w7KC", Bvid.of(170001))
        assertEquals("BV1L9Uoa9EUx", Bvid.of(111298867365120))
        assertEquals(TARGET, Bvid.of(TARGET_AID))
    }

    @Test
    fun anAidItCannotEncodeIsRefused() {
        assertThrows(IllegalArgumentException::class.java) { Bvid.of(0) }
        assertThrows(IllegalArgumentException::class.java) { Bvid.of(-5) }
        assertThrows(IllegalArgumentException::class.java) { Bvid.of(1L shl 51) }
    }

    @Test
    fun everyBvidHasTwelveCharactersAndTheBvPrefix() {
        for (aid in listOf(1L, 170001L, 999_999_999L, (1L shl 51) - 1)) {
            val bvid = Bvid.of(aid)
            assertEquals(bvid, 12, bvid.length)
            assertTrue(bvid, bvid.startsWith("BV1"))
        }
    }
}

class SponsorBlockTest {
    private fun live(bucket: String) = resourceText("sponsorblock/$bucket.json")

    private val page = VideoPage(TARGET_AID, TARGET_CID)

    private fun reply(vararg entries: String, video: String = TARGET) =
        """[{"videoID":"$video","segments":[${entries.joinToString(",")}]}]"""

    private fun entry(
        from: Number,
        to: Number,
        cid: Long = TARGET_CID,
        category: String = "sponsor",
        action: String = "skip",
    ) = """{"cid":"$cid","category":"$category","actionType":"$action","segment":[$from,$to],"UUID":"u"}"""

    @Test
    fun theLiveReplyGivesTheSponsorSegmentOfThePageInMilliseconds() {
        assertEquals(listOf(Segment(30_000, 45_979, SPONSOR)), SponsorBlock.parse(live("0000"), TARGET, page))
    }

    @Test
    fun theOtherVideosOfTheSameHashPrefixAreLeftOut() {
        assertEquals(listOf(Segment(74_947, 91_274, SPONSOR)), SponsorBlock.parse(live("0000"), "BV16he4z2EP7", VideoPage(1, 31869960582)))
        assertEquals(emptyList<Segment>(), SponsorBlock.parse(live("0000"), "BV1missing000", VideoPage(1, 31869960582)))
    }

    @Test
    fun anotherPageOfTheSameVideoHasNoSegmentsOfThisOne() {
        assertEquals(emptyList<Segment>(), SponsorBlock.parse(live("0000"), TARGET, VideoPage(TARGET_AID, TARGET_CID + 1)))
    }

    @Test
    fun aFullVideoLabelIsNotASegmentToSkip() {
        assertEquals(emptyList<Segment>(), SponsorBlock.parse(live("f0f6"), "BV1bEsSe3EBu", VideoPage(1, 25680878228)))
        assertEquals(listOf(Segment(25_825, 72_397, SPONSOR)), SponsorBlock.parse(live("f0f6"), "BV1bfoQYCE3R", VideoPage(1, 29106111628)))
    }

    @Test
    fun everyKnownCategoryOfAPageComesBackWithItsCategory() {
        assertEquals(
            listOf(Segment(0, 273_999, FILLER), Segment(373, 53_365, PREVIEW)),
            SponsorBlock.parse(live("f0f6"), "BV1NTyHY9ELk", VideoPage(1, 26411270379)),
        )
        assertEquals(
            listOf(Segment(312_058, 320_708, INTERACTION), Segment(320_708, 330_883, OUTRO)),
            SponsorBlock.parse(live("d1cc"), "BV1v3SFBUESE", VideoPage(1, 34365636628)),
        )
        assertEquals(listOf(Segment(87_540, 109_341, SPONSOR)), SponsorBlock.parse(live("d1cc"), "BV1GYYk64Era", VideoPage(1, 41884519633)))
    }

    @Test
    fun everyCategoryOfTheRegistryIsKept() {
        val json = reply(*SegmentCategory.entries.mapIndexed { i, c -> entry(i * 10, i * 10 + 5, category = c.key) }.toTypedArray())
        assertEquals(SegmentCategory.entries.mapIndexed { i, c -> Segment(i * 10_000, i * 10_000 + 5_000, c) }, SponsorBlock.parse(json, TARGET, page))
    }

    @Test
    fun onlySkipEntriesOfKnownCategoriesAreKeptAmongEntriesOfOneVideo() {
        val json = reply(
            entry(10, 20),
            entry(30, 40, category = "intro"),
            entry(45, 48, category = "exclusive_access"),
            entry(50, 60, action = "mute"),
            entry(70, 70, action = "poi", category = "poi_highlight"),
            entry(80, 90, cid = TARGET_CID + 1),
            entry(100, 110, action = "full"),
            entry(120, 130, category = "intro", action = "full"),
        )
        assertEquals(listOf(Segment(10_000, 20_000, SPONSOR), Segment(30_000, 40_000, INTRO)), SponsorBlock.parse(json, TARGET, page))
    }

    @Test
    fun touchingSegmentsOfDifferentCategoriesStaySeparateAndOverlappingOnesToo() {
        val json = reply(entry(10, 20), entry(20, 30, category = "outro"), entry(15, 25, category = "filler"))
        assertEquals(
            listOf(Segment(10_000, 20_000, SPONSOR), Segment(15_000, 25_000, FILLER), Segment(20_000, 30_000, OUTRO)),
            SponsorBlock.parse(json, TARGET, page),
        )
    }

    @Test
    fun mergeJoinsAcrossCategoriesAndKeepsTheCategoryOfTheOneThatStartsFirst() {
        val merged = mergeSegments(listOf(Segment(15_000, 25_000, FILLER), Segment(10_000, 20_000, SPONSOR), Segment(40_000, 41_000, INTRO), Segment(25_000, 26_000, OUTRO)))
        assertEquals(listOf(Segment(10_000, 26_000, SPONSOR), Segment(40_000, 41_000, INTRO)), merged)
    }

    @Test
    fun segmentsComeBackSortedByStart() {
        val json = reply(entry(50, 60), entry(10, 20), entry(30, 40))
        assertEquals(listOf(Segment(10_000, 20_000, SPONSOR), Segment(30_000, 40_000, SPONSOR), Segment(50_000, 60_000, SPONSOR)), SponsorBlock.parse(json, TARGET, page))
    }

    @Test
    fun overlappingAndTouchingSegmentsMergeAndASeparatedOneStays() {
        val json = reply(entry(10, 20), entry(15, 18), entry(18.5, 25), entry(25, 26), entry(40, 41))
        assertEquals(listOf(Segment(10_000, 26_000, SPONSOR), Segment(40_000, 41_000, SPONSOR)), SponsorBlock.parse(json, TARGET, page))
    }

    @Test
    fun entriesFromTwoRecordsOfTheSameVideoAreCombined() {
        val json = """[${reply(entry(10, 20)).trim('[', ']')},${reply(entry(5, 12)).trim('[', ']')}]"""
        assertEquals(listOf(Segment(5_000, 20_000, SPONSOR)), SponsorBlock.parse(json, TARGET, page))
    }

    @Test
    fun secondsRoundToTheNearestMillisecond() {
        assertEquals(listOf(Segment(1_235, 2_000, SPONSOR)), SponsorBlock.parse(reply(entry(1.2346, 2.0004)), TARGET, page))
    }

    @Test
    fun anEntryOfTheWrongShapeIsSkippedAndTheRestStay() {
        val json = reply(
            """{"cid":"$TARGET_CID","category":"sponsor","actionType":"skip"}""",
            """{"cid":"$TARGET_CID","category":"sponsor","actionType":"skip","segment":[5]}""",
            """{"cid":"$TARGET_CID","category":"sponsor","actionType":"skip","segment":["a","b"]}""",
            """{"cid":"$TARGET_CID","category":"sponsor","actionType":"skip","segment":[20,10]}""",
            """{"cid":"$TARGET_CID","category":"sponsor","actionType":"skip","segment":[-3,10]}""",
            """{"cid":"$TARGET_CID","category":"sponsor","actionType":"skip","segment":[0,1e300]}""",
            "7",
            entry(10, 20),
        )
        assertEquals(listOf(Segment(10_000, 20_000, SPONSOR)), SponsorBlock.parse(json, TARGET, page))
    }

    @Test
    fun recordsOfTheWrongShapeAreSkipped() {
        assertEquals(emptyList<Segment>(), SponsorBlock.parse("""[1,"x",null,{"videoID":"$TARGET"},{"videoID":"$TARGET","segments":3}]""", TARGET, page))
    }

    @Test
    fun anEmptyListIsNoSegments() {
        assertEquals(emptyList<Segment>(), SponsorBlock.parse("[]", TARGET, page))
    }

    @Test
    fun aReplyThatIsNotAJsonArrayThrows() {
        for (text in listOf("", "<html>502</html>", """{"videoID":"$TARGET"}""", "[{")) {
            assertThrows(text, org.json.JSONException::class.java) { SponsorBlock.parse(text, TARGET, page) }
        }
    }

    @Test
    fun theUrlCarriesOnlyTheFirstFourHexDigitsOfTheSha256OfTheBvid() {
        assertEquals("https://bsb.prts.cc/api/skipSegments/0000", SponsorBlock.url(PRIMARY, TARGET))
        assertEquals("https://bsb.prts.cc/api/skipSegments/f0f6", SponsorBlock.url(PRIMARY, "BV17x411w7KC"))
        assertEquals("https://bsb.prts.cc/api/skipSegments/d1cc", SponsorBlock.url(PRIMARY, "BV1L9Uoa9EUx"))
    }

    @Test
    fun theUrlIsTheGivenServerAndTheSamePath() {
        assertEquals("https://bsb.0doo.dev/api/skipSegments/f0f6", SponsorBlock.url("https://bsb.0doo.dev", "BV17x411w7KC"))
    }

    @Test
    fun theServerListStartsWithThePrimaryAndHasCleanUniqueHttpsUrls() {
        val servers = SponsorBlock.SERVERS
        assertTrue(servers.isNotEmpty())
        assertTrue(servers.first().startsWith("https://bsb.prts.cc"))
        for (s in servers) {
            assertTrue(s, s.startsWith("https://"))
            assertFalse(s, s.endsWith("/"))
        }
        assertEquals(servers, servers.distinct())
    }

    @Test
    fun theLiveFixturesAreSegmentArraysOfTheirBuckets() {
        for ((bucket, bvid) in listOf("0000" to TARGET, "f0f6" to "BV17x411w7KC", "d1cc" to "BV1L9Uoa9EUx")) {
            assertTrue(bucket, SponsorBlock.url(PRIMARY, bvid).endsWith("/$bucket"))
            val records = JSONArray(live(bucket))
            assertTrue(bucket, records.length() > 0)
            for (i in 0 until records.length()) assertTrue(bucket, SponsorBlock.url(PRIMARY, records.getJSONObject(i).getString("videoID")).endsWith("/$bucket"))
        }
    }
}

class SegmentCategoryTest {
    @Test
    fun theRegistryListsTheCategoriesInSettingsOrderWithTheirDefaults() {
        assertEquals(
            listOf("sponsor", "selfpromo", "interaction", "intro", "outro", "preview", "filler", "music_offtopic"),
            SegmentCategory.entries.map { it.key },
        )
        assertEquals(
            listOf(SegmentMode.SKIP, SegmentMode.MARK, SegmentMode.MARK) + List(5) { SegmentMode.OFF },
            SegmentCategory.entries.map { it.defaultMode },
        )
    }

    @Test
    fun everyCategoryHasADistinctOpaqueEnoughColor() {
        assertEquals(SegmentCategory.entries.size, SegmentCategory.entries.map { it.color }.toSet().size)
        for (c in SegmentCategory.entries) assertEquals(c.key, 0xB3, c.color ushr 24)
        assertEquals(0xB300D400.toInt(), SPONSOR.color)
    }

    @Test
    fun keysFindTheirCategoryAndMode() {
        for (c in SegmentCategory.entries) assertEquals(c, SegmentCategory.of(c.key))
        for (m in SegmentMode.entries) assertEquals(m, SegmentMode.of(m.key))
        assertEquals(null, SegmentCategory.of("poi_highlight"))
        assertEquals(null, SegmentMode.of("maybe"))
    }
}
