package io.github.bilienhancer.core

import io.github.bilienhancer.core.Viewunite.EpisodeStatus
import io.github.bilienhancer.core.Viewunite.IntroductionTab
import io.github.bilienhancer.core.Viewunite.Module
import io.github.bilienhancer.core.Viewunite.OgvData
import io.github.bilienhancer.core.Viewunite.OgvIntroduction
import io.github.bilienhancer.core.Viewunite.SectionData
import io.github.bilienhancer.core.Viewunite.ViewEpisode
import io.github.bilienhancer.core.Viewunite.ViewReply
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val VIEW = "bilibili.app.viewunite.v1.View/View"

class RegionViewTest : RegionTest() {
    private fun season(): JSONObject = JSONObject(resourceText("region/season-th-synthetic.json")).getJSONObject("result")

    private fun JSONObject.module(index: Int) = getJSONArray("modules").getJSONObject(index).getJSONObject("data")

    private fun JSONObject.episode(index: Int) = module(0).getJSONArray("episodes").getJSONObject(index)

    private fun request(vararg extra: Pair<String, String>) = proto {
        varint(1, 170001)
        for ((key, value) in extra) message(9) { string(1, key); string(2, value) }
    }

    private val byEpisode = request("ep_id" to "377544", "autoplay" to "0")

    /** What the page gets in place of the refusal. */
    private fun refused(season: JSONObject, router: Router = router(Region.TH), request: ByteArray = byEpisode): ProtoMessage? {
        serve(Region.TH to RegionReply.Ok(season))
        return router.prepareMoss(VIEW, request)!!.recover(-404)?.let(ProtoMessage::parse)
    }

    private fun ProtoMessage.modules() = introductionTabs(this).single().messages(IntroductionTab.MODULES)

    private fun ProtoMessage.sections() = modules().mapNotNull { it.message(Module.SECTION_DATA) }

    private fun ProtoMessage.episodes() = sections().flatMap { it.messages(SectionData.EPISODES) }.associateBy { it.varint(ViewEpisode.EP_ID)!! }

    private fun ProtoMessage.season() = message(ViewReply.SUPPLEMENT)!!.message(2)!!.message(1)!!

    private fun ProtoMessage.limited() = message(ViewEpisode.RIGHTS)?.bool(7) == true

    /** The page loads comments by `aid`, and danmaku by `aid` and `cid`. */
    private fun assertLoadsNothingOfAnotherVideo(episode: ProtoMessage) {
        val standIn = StandInId.of(episode.varint(ViewEpisode.EP_ID)!!)
        assertEquals(listOf<Long?>(standIn, standIn), listOf(episode.varint(ViewEpisode.AID), episode.varint(ViewEpisode.CID)))
        assertTrue("comments and danmaku input stay closed", episode.limited())
    }

    @Test
    fun aRefusedSeasonIsAskedOfTheSoutheastAsianServerAlone() {
        val servers = serve(Region.TH to RegionReply.Ok(season()), Region.HK to RegionReply.Ok(season()))
        RegionUnlock.build = 9240300
        val request = request("season_id" to "37738", "ep_id" to "377544", "from_spmid" to "x")
        val call = router(Region.HK, Region.TH).prepareMoss(VIEW, request)!!
        assertEquals("nobody is asked before the refusal", 0, servers.asked.size)

        assertNotNull(call.recover(-404))

        val asked = servers.asked.single()
        assertEquals(setOf(Region.TH), asked.regions)
        assertEquals("/intl/gateway/v2/ogv/view/app/season", asked.path)
        assertEquals(
            mapOf(
                "season_id" to "37738", "ep_id" to "377544", "s_locale" to "zh_SG",
                "platform" to "android", "mobi_app" to "bstar_a", "build" to "1080003",
            ),
            asked.params,
        )
    }

    @Test
    fun theSeasonBecomesAPageTheAppAccepts() {
        val page = refused(season())!!

        assertEquals("PGC", 2L, page.message(ViewReply.VIEW_BASE)!!.varint(1))
        assertNull("no error code", page.varint(8))
        assertEquals("type.googleapis.com/bilibili.app.viewunite.pgcanymodel.ViewPgcAny", page.message(ViewReply.SUPPLEMENT)!!.string(1))
        assertEquals(listOf(1L, 2L), page.message(ViewReply.TAB)!!.messages(1).map { it.varint(1) })
        assertEquals(listOf(2L, 1L, 21L, 13L, 14L), page.modules().map { it.varint(Module.TYPE) })

        val season = page.season()
        assertEquals(37738L, season.varint(OgvData.SEASON_ID))
        assertEquals("合成番剧（仅限东南亚地区）", season.string(OgvData.TITLE))
        assertEquals(EpisodeStatus.FREE, season.varint(OgvData.STATUS))
        assertEquals(377546L, season.message(OgvData.NEW_EP)!!.varint(1))
        assertFalse("the server account's follow state", season.has(6))

        assertEquals("合成番剧（仅限东南亚地区）", page.modules()[0].message(Module.OGV_TITLE)!!.string(1))
        val introduction = page.modules()[1].message(Module.OGV_INTRODUCTION)!!
        assertEquals("12.3万", introduction.string(OgvIntroduction.FOLLOWERS))
        assertEquals("9.8分", introduction.string(OgvIntroduction.SCORE))
        assertEquals("123.5万播放", introduction.message(OgvIntroduction.PLAY_DATA)!!.string(3))
        assertEquals("日本", introduction.string(OgvIntroduction.AREAS))
        assertEquals("奇幻、战斗", introduction.string(OgvIntroduction.STYLES))
        assertEquals("一段简介。", introduction.string(OgvIntroduction.OVERVIEW))

        val seasons = page.modules()[2].message(Module.OGV_SEASONS)!!.messages(2)
        assertEquals(listOf(37738L, 37739L), seasons.map { it.varint(1) })
        assertEquals("https://www.bilibili.com/bangumi/play/ss37739", seasons[1].string(9))

        val (main, extras) = page.sections()
        assertNull("the main section has the default type", main.varint(SectionData.TYPE))
        assertEquals(2L, extras.varint(SectionData.TYPE))
        assertEquals(listOf(1L, 2L), listOf(main, extras).map { it.varint(SectionData.SECTION_ID) })
        assertEquals(listOf(377544L, 377545L, 377546L, 377550L), page.episodes().keys.toList())
        val first = page.episodes().getValue(377544)
        assertEquals("1", first.string(ViewEpisode.TITLE))
        assertEquals("第1话 开端", first.string(ViewEpisode.SHOW_TITLE))
        assertEquals("https://www.bilibili.com/bangumi/play/ep377544", first.string(ViewEpisode.LINK))
        assertEquals(1920L, first.message(ViewEpisode.DIMENSION)!!.varint(1))
        assertTrue(log.errors.toString(), log.errors.isEmpty())
    }

    @Test
    fun aCapturedSeasonShowsItsPlaysItsRelatedSeasonsAndItsEpisodes() {
        val page = refused(JSONObject(resourceText("region/season-th.json")).getJSONObject("result"))!!

        assertEquals("海贼王", page.season().string(OgvData.TITLE))
        val plays = page.modules()[1].message(Module.OGV_INTRODUCTION)!!.message(OgvIntroduction.PLAY_DATA)!!
        assertEquals(listOf("214748.4万", "214748.4万播放"), listOf(plays.string(2), plays.string(3)))
        val seasons = page.modules()[2].message(Module.OGV_SEASONS)!!.messages(2)
        assertEquals(listOf(37976L to "TV", 37120L to "剧场版1", 37118L to "剧场版2"), seasons.map { it.varint(1) to it.string(3) })
        assertEquals("https://www.bilibili.com/bangumi/play/ss37120", seasons[1].string(9))
        assertEquals("第1集 我是路飞！将要成为海贼王的男人", page.episodes().values.first().string(ViewEpisode.SHOW_TITLE))
        assertEquals(listOf(null, null, "东南亚会员"), page.episodes().values.map { it.message(ViewEpisode.BADGE_INFO)?.string(1) })
        page.episodes().values.forEach(::assertLoadsNothingOfAnotherVideo)
        assertTrue(log.errors.toString(), log.errors.isEmpty())
    }

    @Test
    fun aSeasonThatIsAloneInItsSeriesListsNone() {
        val season = season().apply { getJSONObject("series").getJSONArray("seasons").remove(1) }

        assertTrue(refused(season)!!.modules().none { it.has(Module.OGV_SEASONS) })
    }

    @Test
    fun anEpisodeForMembersOfTheServiceSaysSoAndDoesNotAskForBilibilisMembership() {
        val episodes = refused(season())!!.episodes()

        assertEquals("东南亚会员", episodes.getValue(377545).message(ViewEpisode.BADGE_INFO)!!.string(1))
        assertNull(episodes.getValue(377544).message(ViewEpisode.BADGE_INFO))
        assertTrue(episodes.values.all { it.varint(ViewEpisode.STATUS) == EpisodeStatus.FREE })
    }

    @Test
    fun onlyAnEpisodeWithItsOwnIdsLoadsCommentsAndDanmaku() {
        val episodes = refused(season())!!.episodes()

        for (id in listOf(377544L, 377545L, 377550L)) assertLoadsNothingOfAnotherVideo(episodes.getValue(id))
        val real = episodes.getValue(377546)
        assertEquals(69497122L, real.varint(ViewEpisode.AID))
        assertEquals(120453316L, real.varint(ViewEpisode.CID))
        assertFalse(real.limited())
    }

    @Test
    fun anAidWithoutACidIsNotTheEpisodesOwn() {
        val season = season().apply { episode(0).put("aid", 170001) }

        assertLoadsNothingOfAnotherVideo(refused(season)!!.episodes().getValue(377544))
    }

    @Test
    fun anAidThatEveryEpisodeSharesIsNotTheirs() {
        val season = season().apply { for (i in 0..2) episode(i).put("aid", 170001).put("cid", 279786 + i) }

        val episodes = refused(season)!!.episodes()

        for (id in listOf(377544L, 377545L, 377546L)) assertLoadsNothingOfAnotherVideo(episodes.getValue(id))
    }

    @Test
    fun aSparseSeasonStillOpens() {
        val season = JSONObject("""{"season_id":37738,"rating":null,"modules":[null,{"title":null,"data":{"episodes":[{"id":377544,"title":null},{}]}}]}""")

        val page = refused(season)!!

        assertEquals(1L, page.season().varint(OgvData.SEASON_TYPE))
        assertEquals(2L, page.season().varint(OgvData.MODE))
        assertEquals("a lone section is the main one", 13L, page.modules().last().varint(Module.TYPE))
        assertLoadsNothingOfAnotherVideo(page.episodes().values.single())
        assertTrue(log.errors.toString(), log.errors.isEmpty())
    }

    @Test
    fun everyOtherRuleForThePageTakesTheRebuiltOne() {
        val everything = router(Region.TH, booleans = Features.all.filter { it.key != Features.TRACE }.associate { it.key to true })

        assertEquals(4, refused(season(), everything)!!.episodes().size)
        assertTrue(log.errors.toString(), log.errors.isEmpty())
    }

    @Test
    fun theRefusalStaysWhenThereIsNothingToShow() {
        assertNull("no id", refused(season(), request = request("autoplay" to "0")))
        assertNull("no such id", refused(season(), request = request("ep_id" to "0", "season_id" to "")))
        assertNull("no episodes", refused(season().apply { remove("modules") }))
        assertNull("another region's server", refused(season(), router(Region.HK)))

        val servers = serve(Region.TH to RegionReply.Refused("啥都木有", byServer = true))
        assertNull(router(Region.TH).prepareMoss(VIEW, byEpisode)!!.recover(-404))
        assertEquals(1, servers.asked.size)
        assertTrue(log.errors.toString(), log.errors.isEmpty())
    }

    @Test
    fun anErrorThatIsNotAboutTheRegionStaysBilibilisOwn() {
        val servers = serve(Region.TH to RegionReply.Ok(season()))
        val call = router(Region.TH).prepareMoss(VIEW, request("ep_id" to "377544"))!!

        for (code in listOf(-352, -412, -101, -500, -509, -400)) assertNull("$code", call.recover(code))
        assertEquals(0, servers.asked.size)
        assertNotNull(call.recover(-10403))
    }
}
