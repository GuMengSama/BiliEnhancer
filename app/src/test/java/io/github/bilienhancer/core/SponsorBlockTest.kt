package io.github.bilienhancer.core

import io.github.bilienhancer.core.SegmentCategory.FILLER
import io.github.bilienhancer.core.SegmentCategory.INTERACTION
import io.github.bilienhancer.core.SegmentCategory.INTRO
import io.github.bilienhancer.core.SegmentCategory.JUMPSCARE
import io.github.bilienhancer.core.SegmentCategory.OUTRO
import io.github.bilienhancer.core.SegmentCategory.PADDING
import io.github.bilienhancer.core.SegmentCategory.POI_HIGHLIGHT
import io.github.bilienhancer.core.SegmentCategory.PREVIEW
import io.github.bilienhancer.core.SegmentCategory.SPONSOR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}

class SponsorBlockTest {
    private fun live(bucket: String) = resourceText("sponsorblock/$bucket.json")

    private val page = VideoPage(TARGET_AID, TARGET_CID)

    private fun spansOf(json: String, bvid: String, page: VideoPage) =
        SponsorBlock.parse(json, bvid, page).segments.map { Triple(it.start, it.end, it.category) }

    private fun fullOf(json: String, bvid: String = TARGET, page: VideoPage = this.page) = SponsorBlock.parse(json, bvid, page).full

    private fun reply(vararg entries: String, video: String = TARGET) =
        """[{"videoID":"$video","segments":[${entries.joinToString(",")}]}]"""

    private fun entry(
        from: Number,
        to: Number,
        cid: Long = TARGET_CID,
        category: String = "sponsor",
        action: String = "skip",
        uuid: String = "u",
        videoDuration: Number = 0,
    ) = """{"cid":"$cid","category":"$category","actionType":"$action","segment":[$from,$to],"UUID":"$uuid","videoDuration":$videoDuration}"""

    @Test
    fun theLiveReplyGivesTheSponsorSegmentOfThePageInMillisecondsWithMetadata() {
        val segments = SponsorBlock.parse(live("0000"), TARGET, page).segments
        assertEquals(1, segments.size)
        val seg = segments.single()
        assertEquals(30_000, seg.start)
        assertEquals(45_979, seg.end)
        assertEquals(SPONSOR, seg.category)
        assertEquals(141_233, seg.videoDurationMs)
        assertTrue(seg.uuids.single().isNotEmpty())
    }

    @Test
    fun aFullVideoLabelIsNotASegmentToSkipButLabelsThePage() {
        val marks = SponsorBlock.parse(live("f0f6"), "BV1bEsSe3EBu", VideoPage(1, 25680878228))
        assertEquals(Marks(emptyList(), FullLabel.SPONSOR), marks)
        val normal = SponsorBlock.parse(live("f0f6"), "BV1bfoQYCE3R", VideoPage(1, 29106111628))
        assertEquals(listOf(Triple(25_825, 72_397, SPONSOR)), normal.segments.map { Triple(it.start, it.end, it.category) })
        assertEquals(null, normal.full)
    }

    @Test
    fun theFirstLabelOfTheRegistryWinsAmongSeveralFullEntries() {
        val json = reply(
            entry(0, 0, category = "exclusive_access", action = "full"),
            entry(0, 0, category = "selfpromo", action = "full"),
        )
        assertEquals(FullLabel.SELFPROMO, fullOf(json))
        assertEquals(FullLabel.SPONSOR, fullOf(reply(entry(0, 0, category = "selfpromo", action = "full"), entry(0, 0, action = "full"))))
        assertEquals(FullLabel.EXCLUSIVE_ACCESS, fullOf(reply(entry(0, 0, category = "exclusive_access", action = "full"))))
    }

    @Test
    fun everyKnownCategoryOfAPageComesBackWithItsCategory() {
        assertEquals(
            listOf(Triple(0, 273_999, FILLER), Triple(373, 53_365, PREVIEW)),
            spansOf(live("f0f6"), "BV1NTyHY9ELk", VideoPage(1, 26411270379)),
        )
        assertEquals(
            listOf(Triple(312_058, 320_708, INTERACTION), Triple(320_708, 330_883, OUTRO)),
            spansOf(live("d1cc"), "BV1v3SFBUESE", VideoPage(1, 34365636628)),
        )
        assertEquals(
            listOf(Triple(87_540, 109_341, SPONSOR)),
            spansOf(live("d1cc"), "BV1GYYk64Era", VideoPage(1, 41884519633)),
        )
    }

    @Test
    fun parsesPaddingJumpscareMuteAndPoiHighlightsWhileFilteringUnsupportedActions() {
        val json = reply(
            entry(10, 20, uuid = "u1"),
            entry(30, 40, category = "intro", uuid = "u2"),
            entry(41, 44, category = "padding", uuid = "u3"),
            entry(45, 48, category = "exclusive_access"),
            entry(50, 60, category = "sponsor", action = "mute"),
            entry(62, 65, category = "jumpscare", action = "mute", uuid = "u4"),
            entry(70, 70, category = "poi_highlight", action = "poi", uuid = "u5", videoDuration = 120),
            entry(80, 90, cid = TARGET_CID + 1),
            entry(100, 110, action = "full"),
            entry(120, 130, category = "intro", action = "full"),
        )
        val marks = SponsorBlock.parse(json, TARGET, page)
        assertEquals(
            listOf(
                Segment(10_000, 20_000, SPONSOR, listOf("u1")),
                Segment(30_000, 40_000, INTRO, listOf("u2")),
                Segment(41_000, 44_000, PADDING, listOf("u3")),
                Segment(62_000, 65_000, JUMPSCARE, listOf("u4")),
            ),
            marks.segments,
        )
        assertEquals(listOf(Highlight(70_000, "u5", 120_000)), marks.highlights)
        assertEquals(FullLabel.SPONSOR, marks.full)
    }

    @Test
    fun matchesDurationGuardsAgainstStaleReuploads() {
        assertTrue(SponsorBlock.matchesDuration(0, 120_000))
        assertTrue(SponsorBlock.matchesDuration(120_000, 0))
        assertTrue(SponsorBlock.matchesDuration(120_000, 122_000))
        assertTrue(SponsorBlock.matchesDuration(120_000, 118_000))
        assertFalse(SponsorBlock.matchesDuration(120_000, 122_001))
        assertFalse(SponsorBlock.matchesDuration(120_000, 117_999))
    }

    @Test
    fun touchingSegmentsOfDifferentCategoriesStaySeparateAndOverlappingOnesToo() {
        val json = reply(entry(10, 20), entry(20, 30, category = "outro"), entry(15, 25, category = "filler"))
        assertEquals(
            listOf(Triple(10_000, 20_000, SPONSOR), Triple(15_000, 25_000, FILLER), Triple(20_000, 30_000, OUTRO)),
            spansOf(json, TARGET, page),
        )
    }

    @Test
    fun mergeJoinsAcrossCategoriesAndKeepsTheCategoryOfTheOneThatStartsFirstAndCombinesUuids() {
        val merged = mergeSegments(
            listOf(
                Segment(15_000, 25_000, FILLER, listOf("u2")),
                Segment(10_000, 20_000, SPONSOR, listOf("u1")),
                Segment(40_000, 41_000, INTRO, listOf("u4")),
                Segment(25_000, 26_000, OUTRO, listOf("u3")),
            ),
        )
        assertEquals(
            listOf(
                Segment(10_000, 26_000, SPONSOR, listOf("u1", "u2", "u3")),
                Segment(40_000, 41_000, INTRO, listOf("u4")),
            ),
            merged,
        )
    }

    @Test
    fun parseKeepsUnmergedSegmentsSoStaleDurationNeverPoisonsValidOverlapAndMergeByCategoryJoinsValidOnes() {
        val json = reply(
            entry(40, 41, uuid = "u5"),
            entry(10.0006, 20, uuid = "u1", videoDuration = 100),
            entry(15, 18, uuid = "u2", videoDuration = 100),
            entry(18.5, 25, uuid = "u3", videoDuration = 300), // stale duration
            entry(25, 26, uuid = "u4", videoDuration = 100),
        )
        val raw = SponsorBlock.parse(json, TARGET, page).segments
        assertEquals(5, raw.size)
        val valid = raw.filter { SponsorBlock.matchesDuration(it.videoDurationMs, 100_000) }
        assertEquals(
            listOf(
                Segment(10_001, 20_000, SPONSOR, listOf("u1", "u2"), 100_000),
                Segment(25_000, 26_000, SPONSOR, listOf("u4"), 100_000),
                Segment(40_000, 41_000, SPONSOR, listOf("u5"), 0),
            ),
            mergeByCategory(valid),
        )
    }

    @Test
    fun missingActionTypeDefaultsToSkipInParse() {
        val json = """[{"videoID":"$TARGET","segments":[{"cid":"$TARGET_CID","category":"sponsor","segment":[10,20],"UUID":"u1"}]}]"""
        assertEquals(listOf(Triple(10_000, 20_000, SPONSOR)), spansOf(json, TARGET, page))
    }

    @Test
    fun parseAllPreservesEveryRawSegmentIncludingFullAndPoi() {
        val json = reply(
            entry(0, 0, category = "exclusive_access", action = "full", uuid = "f1"),
            entry(12.5, 24.0, category = "sponsor", action = "skip", uuid = "s1"),
            entry(50.0, 50.0, category = "poi_highlight", action = "poi", uuid = "p1"),
            entry(5.0, 9.0, cid = TARGET_CID + 1, uuid = "other"),
        )
        val raw = SponsorBlock.parseAll(json, TARGET, TARGET_CID.toString())
        assertEquals(listOf("f1", "s1", "p1"), raw.map { it.uuid })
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
        assertEquals(listOf(Triple(10_000, 20_000, SPONSOR)), spansOf(json, TARGET, page))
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
}

class SegmentCategoryTest {
    @Test
    fun theRegistryListsTheCategoriesInSettingsOrderWithTheirDefaults() {
        assertEquals(
            listOf(
                "sponsor", "selfpromo", "interaction", "intro", "outro", "preview",
                "filler", "music_offtopic", "padding", "jumpscare", "poi_highlight",
            ),
            SegmentCategory.entries.map { it.key },
        )
        assertEquals(
            listOf(SegmentMode.SKIP, SegmentMode.MARK, SegmentMode.MARK) +
                List(7) { SegmentMode.OFF } +
                listOf(SegmentMode.MANUAL),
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
        assertEquals(POI_HIGHLIGHT, SegmentCategory.of("poi_highlight"))
        assertEquals(null, SegmentCategory.of("exclusive_access"))
        assertEquals(null, SegmentMode.of("maybe"))
    }
}
