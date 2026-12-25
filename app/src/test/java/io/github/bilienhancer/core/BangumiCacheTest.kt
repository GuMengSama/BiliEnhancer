package io.github.bilienhancer.core

import io.github.bilienhancer.core.Viewunite.IntroductionTab
import io.github.bilienhancer.core.Viewunite.Module
import io.github.bilienhancer.core.Viewunite.SectionData
import io.github.bilienhancer.core.Viewunite.ViewEpisode
import io.github.bilienhancer.core.Viewunite.ViewReply
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val VIEW = "bilibili.app.viewunite.v1.View/View"
private const val SECTIONS = "bilibili.pgc.gateway.view.v1.View/SeasonSectionsForCache"
private const val AUTH = "video.biz.offline.base.infra.auth.EpAuthResult"
private const val PGC_VIEW = "type.googleapis.com/bilibili.app.viewunite.pgcanymodel.ViewPgcAny"

class BangumiCacheTest : RegionTest() {
    private val cache = mapOf(Features.BANGUMI_CACHE to true)

    private fun cacheRouter(regionUnlock: Boolean = false) =
        router(Region.TH, booleans = cache + (Features.REGION_UNLOCK to regionUnlock))

    /** A page whose season has [rights], with the restricted episodes of the captured reply. */
    private fun view(type: String = PGC_VIEW, rights: (ProtoMessage) -> Unit = {}): ByteArray =
        ProtoMessage.edit(fixture("bilibili.app.viewunite.v1.View_View", "area-limit.bin")) { reply ->
            reply.addMessage(ViewReply.SUPPLEMENT, ProtoMessage.build { any ->
                any.setString(1, type)
                any.addMessage(2, ProtoMessage.build { it.addMessage(1, ProtoMessage.build { season -> season.addMessage(5, ProtoMessage.build(rights)) }) })
            })
        }

    private fun ProtoMessage.seasonRights() = message(ViewReply.SUPPLEMENT)!!.message(2)!!.message(1)!!.message(5)!!

    private fun ProtoMessage.episodes() = introductionTabs(this).flatMap { it.messages(IntroductionTab.MODULES) }
        .mapNotNull { it.message(Module.SECTION_DATA) }.flatMap { it.messages(SectionData.EPISODES) }

    private fun ProtoMessage.downloadable() = message(ViewEpisode.RIGHTS)?.bool(1) == true

    @Test
    fun theButtonAndEveryEpisodeOfASeasonWithoutTheDownloadRightOpen() {
        val page = ProtoMessage.parse(cacheRouter().applyMoss(VIEW, view { it.setVarint(3, 1) }))

        assertEquals(true, page.seasonRights().bool(1))
        assertEquals("the other rights stay", true, page.seasonRights().bool(3))
        assertEquals(2, page.episodes().size)
        assertTrue(page.episodes().all { it.downloadable() })
    }

    @Test
    fun aMembersOnlyCacheStaysMembersOnly() {
        val page = ProtoMessage.parse(cacheRouter().applyMoss(VIEW, view { it.setVarint(15, 1) }))

        assertEquals(true, page.seasonRights().bool(15))
    }

    /** The captured page with [season] as its season, whose episodes are of another region unless [open]. */
    private fun memberPage(id: Long, open: Boolean = false): ByteArray = ProtoMessage.edit(view { it.setVarint(15, 1) }) { page ->
        val season = page.message(ViewReply.SUPPLEMENT)!!.message(2)!!.message(1)!!
        season.setVarint(2, id)
        season.addMessage(6, ProtoMessage.build { it.setVarint(6, 0) })
        season.addMessage(29, ProtoMessage.build { it.setString(1, "vip") })
        for (episode in page.episodes()) {
            episode.setVarint(ViewEpisode.STATUS, 13)
            if (open) episode.message(ViewEpisode.RIGHTS)?.remove(7)
        }
    }

    private fun Router.opened(page: ByteArray) = prepareMoss(VIEW, ByteArray(0))!!.reply(page)

    private fun ProtoMessage.season() = message(ViewReply.SUPPLEMENT)!!.message(2)!!.message(1)!!

    @Test
    fun theSheetAsksForNoMembershipInASeasonOfAnotherRegion() {
        val season = ProtoMessage.parse(cacheRouter(regionUnlock = true).opened(memberPage(1))).season()

        assertEquals(true, season.message(6)!!.bool(4))
        assertTrue(season.message(5)!!.bool(15) != true)
        assertTrue(!season.has(29))
    }

    @Test
    fun theSheetKeepsAskingForMembershipElsewhere() {
        val kept = mapOf(
            "a season of this region" to cacheRouter(regionUnlock = true).opened(memberPage(2, open = true)),
            "without 番剧地区解锁" to cacheRouter().applyMoss(VIEW, memberPage(3)),
        )
        for ((name, page) in kept) {
            val season = ProtoMessage.parse(page).season()
            assertTrue(name, season.message(6)!!.bool(4) != true)
            assertEquals(name, true, season.message(5)!!.bool(15))
            assertTrue(name, season.has(29))
        }
    }

    @Test
    fun aSeasonThatIsNoLongerRestrictedAsksForMembershipAgain() {
        val router = cacheRouter(regionUnlock = true)
        router.opened(memberPage(4))

        val season = ProtoMessage.parse(router.opened(memberPage(4, open = true))).season()

        assertTrue(season.message(6)!!.bool(4) != true)
        assertEquals(true, season.message(5)!!.bool(15))
        assertTrue(season.has(29))
    }

    /** Its episodes carry no mark of the restriction. */
    @Test
    fun theSheetAsksForNoMembershipInASeasonOnlyTheServerHas() {
        val json = JSONObject(resourceText("region/season-th.json"))
        val episodes = json.getJSONObject("result").getJSONArray("modules").getJSONObject(0).getJSONObject("data").getJSONArray("episodes")
        // With ids of their own the episodes have comments, so the page does not mark them.
        for (i in 0 until episodes.length()) episodes.getJSONObject(i).put("aid", 100 + i).put("cid", 200 + i)
        serve(Region.TH to RegionReply.of(200, json.toString()))
        val request = proto { message(9) { string(1, "season_id"); string(2, "37976") } }

        val season = ProtoMessage.parse(cacheRouter(regionUnlock = true).prepareMoss(VIEW, request)!!.recover(-404)!!).season()

        assertEquals(true, season.message(6)!!.bool(4))
    }

    private class Video(@Suppress("unused") private val g: BizType) {
        enum class BizType { UGC, OGV }
    }

    private class Group(@Suppress("unused") private val a: Video?)

    @Test
    fun onlyADownloadOfAnEpisodeSkipsTheMemberCheck() {
        val name = Video::class.java.name

        assertTrue(downloadsEpisode(Group(Video(Video.BizType.OGV)), name))
        assertTrue(!downloadsEpisode(Group(Video(Video.BizType.UGC)), name))
        assertTrue(!downloadsEpisode(Group(null), name))
    }

    @Test
    fun theOrdinaryVideoPageStaysAsItIs() {
        val video = fixture("bilibili.app.viewunite.v1.View_View", "plain-1.bin")

        assertSame(video, cacheRouter().applyMoss(VIEW, video))
    }

    @Test
    fun everyEpisodeIsInTheListToPickFromEvenOneWithoutRights() {
        val reply = proto {
            message(1) {
                message(7) { varint(1, 11); message(22) { varint(7, 1); string(9, "vip") } }
                message(7) { varint(1, 12) }
            }
        }

        val episodes = ProtoMessage.parse(cacheRouter().applyMoss(SECTIONS, reply)).message(1)!!.messages(7)

        assertTrue(episodes.all { it.downloadable() })
        assertEquals("vip", episodes.first().message(22)!!.string(9))
    }

    @Test
    fun onlyTheAreaCodeOfACachedEpisodePasses() {
        val answer = """{"code":0,"data":{"login":true,"ep_qn_check_list":[{"ep_id":1,"code":13},{"ep_id":2,"code":3},{"ep_id":3,"code":0}]}}"""

        val list = JSONObject(cacheRouter().applyKx(AUTH, answer, "data")).getJSONObject("data").getJSONArray("ep_qn_check_list")

        assertEquals(listOf(0, 3, 0), (0 until 3).map { list.getJSONObject(it).getInt("code") })
        assertTrue(log.errors.toString(), log.errors.isEmpty())
    }

    @Test
    fun aSeasonBilibiliRefusesListsTheEpisodesOfTheSoutheastAsiaServer() {
        val season = JSONObject(resourceText("region/season-th-synthetic.json")).getJSONObject("result")
        val servers = serve(Region.TH to RegionReply.Ok(season))
        val call = cacheRouter(regionUnlock = true).prepareMoss(SECTIONS, proto { varint(2, 37738) })!!

        assertEquals(null, call.recover(-500))
        assertEquals(0, servers.asked.size)
        val sections = ProtoMessage.parse(call.recover(-404)!!).messages(1)

        assertEquals("37738", servers.asked.single().params["season_id"])
        val episodes = sections.flatMap { it.messages(7) }
        assertTrue(episodes.any { it.downloadable() } && episodes.all { it.varint(1)!! > 0 })
    }
}
