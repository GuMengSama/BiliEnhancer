package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Test

private const val TARGET = "BV1Yo3sz6EbG"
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
        assertEquals(listOf(Segment(30_000, 45_979)), SponsorBlock.parse(live("0000"), TARGET, page))
    }

    @Test
    fun onlyTheSponsorSkipEntryIsKeptAmongEntriesOfOneVideo() {
        val json = reply(
            entry(10, 20),
            entry(30, 40, category = "intro"),
            entry(50, 60, action = "mute"),
            entry(70, 70, action = "poi"),
            entry(80, 90, cid = TARGET_CID + 1),
            entry(100, 110, action = "full"),
        )
        assertEquals(listOf(Segment(10_000, 20_000)), SponsorBlock.parse(json, TARGET, page))
    }

    @Test
    fun overlappingAndTouchingSegmentsMergeAndASeparatedOneStays() {
        val json = reply(entry(40, 41), entry(10.0006, 20), entry(15, 18), entry(18.5, 25), entry(25, 26))
        assertEquals(listOf(Segment(10_001, 26_000), Segment(40_000, 41_000)), SponsorBlock.parse(json, TARGET, page))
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
        assertEquals(listOf(Segment(10_000, 20_000)), SponsorBlock.parse(json, TARGET, page))
    }

    @Test
    fun theUrlCarriesOnlyTheFirstFourHexDigitsOfTheSha256OfTheBvid() {
        assertEquals("https://bsb.prts.cc/api/skipSegments/0000", SponsorBlock.url(TARGET))
        assertEquals("https://bsb.prts.cc/api/skipSegments/f0f6", SponsorBlock.url("BV17x411w7KC"))
        assertEquals("https://bsb.prts.cc/api/skipSegments/d1cc", SponsorBlock.url("BV1L9Uoa9EUx"))
    }
}
