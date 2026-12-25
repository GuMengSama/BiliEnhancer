package io.github.bilienhancer.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ALL = "bilibili.polymer.app.search.v1.Search/SearchAll"
private const val BY_TYPE = "bilibili.polymer.app.search.v1.Search/SearchByType"

class RegionSearchTest : RegionTest() {
    private val allPage = fixture("bilibili.polymer.app.search.v1.Search_SearchAll", "iphone.bin")
    private val nothing = fixture("bilibili.polymer.app.search.v1.Search_SearchByType", "no-result.bin")

    private fun allRequest(keyword: String, next: String = "", more: ProtoWriter.() -> Unit = {}) = proto {
        string(1, keyword)
        message(10) {
            varint(1, 20)
            if (next.isNotEmpty()) string(2, next)
        }
        more()
    }

    private fun typeRequest(keyword: String) = proto {
        varint(1, 7)
        string(2, keyword)
    }

    private fun body(name: String) = RegionReply.Ok(JSONObject(resourceText("region/$name.json")))

    private fun season(id: Long, title: String) =
        JSONObject().put("season_id", id).put("goto", "bangumi").put("uri", "https://www.bilibili.com/bangumi/play/ss$id").put("title", title)

    private fun found(vararg items: JSONObject) = RegionReply.Ok(JSONObject().put("data", JSONObject().put("items", JSONArray(items.toList()))))

    private fun ByteArray.items(field: Int) = ProtoMessage.parse(this).messages(field)

    private fun ByteArray.seasons(field: Int) = items(field).map { it.message(38)?.varint(20) }

    /** [allPage] opened by [cards]. */
    private fun allPageAfter(cards: List<ByteArray>): ByteArray = ProtoMessage.edit(allPage) { reply ->
        val rest = reply.messages(4).map { it.toByteArray() }
        reply.remove(4)
        (cards + rest).forEach { reply.addMessage(4, it) }
    }

    private fun titlesAdded(keyword: String, vararg titles: String): List<Long?> {
        serve(Region.HK to found(*titles.mapIndexed { i, title -> season(i + 1L, title) }.toTypedArray()))
        return router(Region.HK).prepareMoss(ALL, allRequest(keyword))!!.reply(allPage).seasons(4).filterNotNull()
    }

    @Test
    fun theMixedPageOpensWithTheSeasonsWhoseTitleMatches() {
        val servers = serve(Region.HK to body("search"))

        val edited = router(Region.HK).prepareMoss(ALL, allRequest("香蕉喵"))!!.reply(allPage)

        val items = edited.items(4)
        val official = allPage.items(4)
        assertEquals("香蕉怪大叔 stays out", listOf<Long?>(28589, 5026, null), edited.seasons(4).take(3))
        assertEquals(official.size + 2, items.size)
        official.forEachIndexed { i, item -> assertArrayEquals(item.toByteArray(), items[i + 2].toByteArray()) }
        assertEquals("bangumi", items[0].string(3))
        assertEquals("a frame of its own", 1L, items[0].varint(75))
        assertEquals("https://www.bilibili.com/bangumi/play/ss28589?story_mode=0", items[0].message(38)!!.message(27)!!.string(2))
        val call = servers.asked.single().calls.single()
        assertEquals("7", call.params["type"])
        assertEquals("香蕉喵", call.params["keyword"])
        assertTrue(log.errors.toString(), log.errors.isEmpty())
    }

    @Test
    fun theMixedPageTakesThreeSeasonsPerRegionBelowTheOfficialOnesAndEachOnce() {
        val cluster = proto {
            message(65) {
                message(2) { message(38) { varint(20, 2) } }
                message(3) { message(5) { varint(30, 3) } }
            }
        }
        val official = proto {
            string(1, "https://www.bilibili.com/bangumi/play/ss4?theme=movie")
            message(38) { varint(20, 1) }
        }
        val related = proto { message(20) { message(6) { varint(30, 5) } } }
        serve(
            Region.HK to found(*(1L..9L).map { season(it, "银魂 $it") }.toTypedArray()),
            Region.TW to found(season(6, "银魂"), season(20, "银魂")),
        )

        val edited = router(Region.HK, Region.TW).prepareMoss(ALL, allRequest("银魂"))!!.reply(allPageAfter(listOf(official, cluster, related)))

        assertEquals(listOf(1L, null, null, 6L, 20L, 7L, 8L, null), edited.seasons(4).take(8))
        assertEquals(allPage.items(4).size + 7, edited.items(4).size)
    }

    @Test
    fun aSeasonStaysOnTheMixedPageWhenOnlyAnotherRegionsTitleMatches() {
        serve(
            Region.HK to found(season(1, "進擊的巨人"), *(2L..5L).map { season(it, "进击的巨人 $it") }.toTypedArray()),
            Region.TW to found(season(1, "进击的巨人")),
        )

        val edited = router(Region.HK, Region.TW).prepareMoss(ALL, allRequest("进击的巨人"))!!.reply(allPage)

        assertEquals("three of Hong Kong, one of Taiwan", listOf<Long?>(2, 1, 3, 4, null), edited.seasons(4).take(5))
        assertEquals("进击的巨人", edited.items(4)[1].message(38)!!.string(1))
        assertEquals(allPage.items(4).size + 4, edited.items(4).size)
    }

    @Test
    fun blocksThePageOnlyDrawsAtTheTopStayThere() {
        val ip = proto { string(3, "ip_info_card"); varint(75, 3); varint(89, 1) }
        val campaign = proto { message(67) { string(1, "campaign") } }
        serve(Region.HK to found(season(1, "银魂")))
        val router = router(Region.HK)

        val belowIp = router.prepareMoss(ALL, allRequest("银魂"))!!.reply(allPageAfter(listOf(ip, ip)))
        val belowCampaign = router.prepareMoss(ALL, allRequest("银魂"))!!.reply(
            ProtoMessage.edit(allPageAfter(listOf(campaign))) { it.message(12)!!.setVarint(11, 3) },
        )

        assertEquals(2, belowIp.seasons(4).indexOf(1L))
        assertEquals(4, belowCampaign.seasons(4).indexOf(1L))
    }

    @Test
    fun aTitleMatchesWhateverItsSpacesCaseWidthOrScript() {
        assertEquals(listOf<Long?>(1), titlesAdded("darling in  the FRANXX", "DARLING in the FRANXX（僅限港澳台地區）", "Darling"))
        assertEquals(listOf<Long?>(1), titlesAdded("spy family 第二季", "SPY×ＦＡＭＩＬＹ 第二季", "SPY×FAMILY 第三季"))
        assertEquals(
            "a highlighted stretch as long as the keyword",
            listOf<Long?>(1),
            titlesAdded("香蕉喵 伙伴们", "<em class=\"keyword\">香蕉喵</em> <em class=\"keyword\">夥伴們</em>", "<em class=\"keyword\">香蕉</em>怪大叔"),
        )
        assertEquals(emptyList<Long?>(), titlesAdded("!!", "Working!!"))
    }

    @Test
    fun theMixedPageStaysAsItIsWhenNothingMatchesOrAServerFails() {
        serve(Region.HK to body("search"))
        assertSame(allPage, router(Region.HK).prepareMoss(ALL, allRequest("iphone"))!!.reply(allPage))

        serve(Region.HK to RegionReply.Refused("请求超时"))
        assertSame(allPage, router(Region.HK).prepareMoss(ALL, allRequest("香蕉喵"))!!.reply(allPage))
    }

    @Test
    fun laterAndFilteredMixedPagesAskNobody() {
        val servers = serve(Region.HK to body("search"))
        val router = router(Region.HK)

        assertSame(allPage, router.prepareMoss(ALL, allRequest("香蕉喵", next = "page2"))!!.reply(allPage))
        assertSame(allPage, router.prepareMoss(ALL, allRequest("香蕉喵") { varint(2, 1) })!!.reply(allPage))
        assertSame(allPage, router.prepareMoss(ALL, allRequest("香蕉喵") { message(22) { string(1, "duration"); string(2, "1") } })!!.reply(allPage))
        assertEquals(0, servers.asked.size)
    }

    @Test
    fun aSoutheastAsiaSeasonArrivesAsABangumiCard() {
        val servers = serve(Region.TH to body("search-th"), Region.HK to found(season(37122, "海贼王 狂热行动")))
        RegionUnlock.build = 9240300

        val edited = router(Region.HK, Region.TH).prepareMoss(BY_TYPE, typeRequest("海贼王"))!!.reply(nothing)

        val calls = servers.asked.single().calls.associateBy { it.region }
        assertEquals("/x/v2/search/type", calls[Region.HK]!!.path)
        assertFalse("s_locale" in calls[Region.HK]!!.params)
        val call = calls[Region.TH]!!
        assertEquals("/intl/gateway/v2/app/search/type", call.path)
        assertEquals("zh_SG", call.params["s_locale"])
        assertEquals("bstar_a", call.params["mobi_app"])
        assertEquals("1080003", call.params["build"])
        assertEquals(listOf("android", "9240300"), listOf("mobi_app", "build").map(calls[Region.HK]!!.params::get))

        val item = edited.items(6).single { it.message(38)!!.varint(20) == 37976L }
        assertEquals("https://www.bilibili.com/bangumi/play/ss37976", item.string(1))
        assertEquals("37976", item.string(2))
        assertEquals("bangumi", item.string(3))
        val card = item.message(38)!!
        assertEquals("<em class=\"keyword\">海贼</em><em class=\"keyword\">王</em>", card.string(1))
        assertEquals("https://pic.bstarstatic.com/ogv/75312378c7c86827c23df7004bc55fc8.png", card.string(2))
        assertEquals(1L, card.varint(3))
        assertTrue("the only line of facts the card shows", card.string(33)!!.startsWith("ดัดแปลงจากมังงะ | "))
        assertFalse("Bilibili cannot follow it", card.has(30))
        assertEquals("both regions have it", 1, edited.seasons(6).count { it == 37122L })
    }

    @Test
    fun aServersNoticeTakesNoPlaceOnTheMixedPage() {
        serve(Region.TH to body("search-th"))

        val edited = router(Region.TH).prepareMoss(ALL, allRequest("海贼王"))!!.reply(allPage)

        assertEquals(listOf<Long?>(37976, 2094678, 37122, null), edited.seasons(4).take(4))
    }

    @Test
    fun aServersNoticeIsNoSeasonInTheBangumiTabEither() {
        serve(Region.TH to body("search-th"))

        val edited = router(Region.TH).prepareMoss(BY_TYPE, typeRequest("海贼王"))!!.reply(nothing)

        assertEquals(listOf<Long?>(37976, 2094678, 37122, 37642, 2094552, 38072), edited.seasons(6).take(6))
    }

    @Test
    fun everyLinkToASeasonOrAnEpisodeCounts() {
        val links = listOf("https://www.bilibili.com/bangumi/play/ep5", "bilibili://bangumi/season/5", "bilibili://pgc/season/ep/5", "bstar://bangumi/season/5")
        for (link in links) {
            serve(Region.HK to found(season(5, "海贼王").put("uri", link)))
            assertEquals(link, 5L, router(Region.HK).prepareMoss(BY_TYPE, typeRequest("海贼王"))!!.reply(nothing).seasons(6).first())
        }
    }

    @Test
    fun aLinkOfTheSoutheastAsiaAppBecomesOneThisAppOpens() {
        serve(Region.TH to found(season(37976, "海贼王").put("uri", "bstar://bangumi/season/37976")))

        val edited = router(Region.TH).prepareMoss(ALL, allRequest("海贼王"))!!.reply(allPage)

        assertEquals("https://www.bilibili.com/bangumi/play/ss37976", edited.items(4).first().string(1))
    }

    @Test
    fun seasonsReplaceTheNoResultHeaderAndComeBeforeTheRecommendations() {
        serve(Region.HK to found(season(21680, "DARLING in the FRANXX")))

        val edited = router(Region.HK).prepareMoss(BY_TYPE, typeRequest("DARLING in the FRANXX"))!!.reply(nothing)

        assertEquals(listOf<Long?>(21680, 6260, 28747, 48578), edited.seasons(6))
        nothing.items(6).drop(1).forEachIndexed { i, item -> assertArrayEquals(item.toByteArray(), edited.items(6)[i + 1].toByteArray()) }
    }

    @Test
    fun aSeasonThatIsAlsoRecommendedComesFirstAndOnce() {
        serve(Region.HK to found(season(28747, "凡人修仙传")))

        val edited = router(Region.HK).prepareMoss(BY_TYPE, typeRequest("凡人修仙传"))!!.reply(nothing)

        assertEquals("no header, and the season is not recommended again", listOf<Long?>(28747, 6260, 48578), edited.seasons(6))
        assertEquals("the server's card", "https://www.bilibili.com/bangumi/play/ss28747", edited.items(6).first().string(1))
        val recommended = nothing.items(6).filter { it.message(38)?.varint(20) in listOf(6260L, 48578L) }
        recommended.forEachIndexed { i, item -> assertArrayEquals(item.toByteArray(), edited.items(6)[i + 1].toByteArray()) }
    }

    @Test
    fun aServersOwnRecommendationsAreNotResults() {
        val header = JSONObject().put("goto", "hot_recommend").put("title", "暂无搜索结果，\n为你推荐热门内容")
        serve(Region.HK to found(header, season(38157, "银魂")))

        assertSame(nothing, router(Region.HK).prepareMoss(BY_TYPE, typeRequest("DARLING in the FRANXX"))!!.reply(nothing))
    }
}
