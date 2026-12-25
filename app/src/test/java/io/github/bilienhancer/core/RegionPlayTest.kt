package io.github.bilienhancer.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val PLAY = "bilibili.app.playerunite.v1.Player/PlayViewUnite"
private const val EPISODE = 377544L
private val STAND_IN = StandInId.of(EPISODE)

/** An episode only Southeast Asia has, for which Bilibili answers `PlayViewUnite` with an error. */
class RegionPlayTest : RegionTest() {
    private fun playurl() = JSONObject(resourceText("region/playurl-th-synthetic.json"))

    private fun ok(body: JSONObject = playurl()) = RegionReply.Ok(body)

    private fun request(aid: Long = 0, cid: Long = 0, download: Long = 0, vararg extra: Pair<String, String> = arrayOf("ep_id" to "$EPISODE")) = proto {
        message(1) {
            if (aid > 0) varint(1, aid)
            if (cid > 0) varint(2, cid)
            varint(3, 80)
            if (download > 0) varint(6, download)
        }
        for ((key, value) in extra) {
            message(4) {
                string(1, key)
                string(2, value)
            }
        }
    }

    /** What the player gets when Bilibili refuses [request], null for the refusal itself. */
    private fun Router.refused(request: ByteArray = request()): ProtoMessage? = prepareMoss(PLAY, request)!!.recover(-404)?.let(ProtoMessage::parse)

    private fun ProtoMessage.business() = message(5)!!.message(2)!!.message(3)!!

    private fun ProtoMessage.startDialog() = message(9)?.messages(1)?.singleOrNull { it.string(1) == "start_playing" }?.message(2)

    /** Each `play_arc_conf` type and whether it is supported. */
    private fun ProtoMessage.controls() = message(2)!!.messages(1).associate { it.varint(1) to (it.message(2)?.bool(1) == true) }

    @Test
    fun aRefusedEpisodePlaysFromTheSoutheastAsiaServer() {
        val servers = serve(Region.TH to ok())
        RegionUnlock.build = 9240300

        val reply = router(Region.HK, Region.TH).refused(request(extra = arrayOf("ep_id" to "$EPISODE", "season_id" to "37738")))!!

        val vod = reply.message(1)!!
        assertEquals(32L, vod.varint(1))
        assertEquals("flv480", vod.string(2))
        assertEquals(240372L, vod.varint(3))
        assertEquals(7L, vod.varint(4))
        val streams = vod.messages(5).associateBy { it.message(1)!!.varint(1) }
        assertEquals(listOf<Long?>(112, 80, 64, 32, 16), streams.keys.toList())
        assertEquals(setOf<Long?>(32, 16), streams.filterValues { it.has(2) }.keys)
        val video = streams.getValue(32).message(2)!!
        assertTrue(video.string(1)!!.endsWith("13073143_p1-1-30032.m4s"))
        assertEquals(2, video.strings(2).size)
        assertEquals(30280L, video.varint(7))
        assertEquals(listOf<Long?>(30216, 30280, 30232), vod.messages(6).map { it.varint(1) })

        val arc = reply.message(6)!!
        assertEquals("a bangumi, or the page does not start", 2L, arc.varint(1))
        assertEquals(listOf<Long?>(STAND_IN, STAND_IN), listOf(arc.varint(2), arc.varint(3)))
        assertEquals(listOf<Long?>(1920, 1080), listOf(arc.message(7)!!.varint(1), arc.message(7)!!.varint(2)))
        assertEquals(241L, arc.varint(8))
        assertEquals(240372L, arc.varint(11))

        assertEquals("type.googleapis.com/bilibili.app.playerunite.pgcanymodel.PGCAnyModel", reply.message(5)!!.string(1))
        val episode = reply.business().message(18)!!
        assertEquals(EPISODE, episode.varint(1))
        assertEquals(listOf<Long?>(STAND_IN, STAND_IN), listOf(episode.varint(2), episode.varint(3)))
        assertEquals(37738L, episode.message(5)!!.varint(1))
        assertEquals(1L, episode.message(5)!!.varint(2))
        assertNull(reply.startDialog())

        val asked = servers.asked.single()
        assertEquals(setOf(Region.TH), asked.regions)
        assertEquals("/intl/gateway/v2/ogv/playurl", asked.path)
        assertEquals(
            mapOf(
                "ep_id" to "$EPISODE", "qn" to "80", "fnver" to "0", "fnval" to "4048", "fourk" to "1", "s_locale" to "zh_SG",
                "platform" to "android", "mobi_app" to "bstar_a", "build" to "1080003",
            ),
            asked.params,
        )
        assertEquals(Unlocked(Region.TH, EPISODE, 37738), RegionUnlock.unlocked(STAND_IN))
        assertTrue(log.errors.toString(), log.errors.isEmpty())
    }

    @Test
    fun aCapturedReplyPlaysAndDoesNotAskForBilibilisMembership() {
        serve(Region.TH to ok(JSONObject(resourceText("region/playurl-th.json"))))

        val vod = router(Region.TH).refused()!!.message(1)!!

        assertEquals(64L, vod.varint(1))
        assertEquals(1500041L, vod.varint(3))
        val streams = vod.messages(5)
        assertEquals(listOf<Long?>(112, 64, 32), streams.map { it.message(1)!!.varint(1) })
        assertTrue(streams.all { it.message(2)!!.string(1)!!.startsWith("https://upos-sz-mirrorcosbstar1.bilivideo.com/iupxcodeboss/") })
        assertTrue("the membership is that of another service", streams.none { it.message(1)!!.has(6) || it.message(1)!!.has(7) })
        assertEquals("1080P(HD)", streams.first().message(1)!!.string(11))
        assertTrue(log.errors.toString(), log.errors.isEmpty())
    }

    @Test
    fun aQualityKeepsTheAudioTrackTheServerPairsItWithWhenThereIsOne() {
        fun paired(change: (JSONObject) -> Unit = {}): Map<Long?, Long?> {
            val body = JSONObject(resourceText("region/playurl-th.json")).also { change(it.getJSONObject("data").getJSONObject("video_info")) }
            serve(Region.TH to ok(body))
            return router(Region.TH).refused()!!.message(1)!!.messages(5).associate { it.message(1)!!.varint(1) to it.message(2)!!.varint(7) }
        }

        assertEquals(mapOf<Long?, Long?>(112L to 30280L, 64L to 30232L, 32L to 30216L), paired())
        assertEquals(
            "the best one for a track that is not there",
            mapOf<Long?, Long?>(112L to 30280L, 64L to 30232L, 32L to 30280L),
            paired { info -> info.getJSONArray("dash_audio").run { remove((0 until length()).single { getJSONObject(it).getInt("id") == 30216 }) } },
        )
    }

    /** A server with the season of [EPISODE] and its three followers, the last of which has ids of its own. Gives the calls it gets. */
    private fun serveSeason(change: (index: Int, episode: JSONObject) -> Unit = { _, _ -> }): List<RegionCall> {
        val season = JSONObject(resourceText("region/season-th-synthetic.json")).getJSONObject("result")
        val episodes = season.getJSONArray("modules").getJSONObject(0).getJSONObject("data").getJSONArray("episodes")
        for (index in 0 until episodes.length()) change(index, episodes.getJSONObject(index))
        val asked = ArrayList<RegionCall>()
        RegionUnlock.servers = object : RegionServers {
            override fun ask(calls: List<RegionCall>, timeoutMs: Long, first: Region?, all: Boolean, usable: (Region, RegionReply) -> Boolean): Map<Region, RegionReply> {
                asked += calls
                return calls.associate { it.region to ok(if ("season" in it.path) season else playurl()) }
            }
        }
        return asked
    }

    private fun List<RegionCall>.ids() = map { it.params.filterKeys { key -> key.endsWith("_id") } }

    private fun ProtoMessage.episodeIds() = business().message(18)!!.let { episode -> listOf(1, 2, 3).map(episode::varint) }

    /** The page then gives the episode the same ids, and marks it as the one that plays. */
    @Test
    fun aRefusedSeasonPlaysItsFirstEpisode() {
        val asked = serveSeason()

        val reply = router(Region.HK, Region.TH).refused(request(extra = arrayOf("season_id" to "37738")))!!

        assertEquals(listOf(mapOf("season_id" to "37738"), mapOf("ep_id" to "$EPISODE")), asked.ids())
        assertEquals(listOf<Long?>(EPISODE, STAND_IN, STAND_IN), reply.episodeIds())
        assertEquals(37738L, reply.business().message(18)!!.message(5)!!.varint(1))
        assertTrue(reply.message(1)!!.has(5))
        assertTrue(log.errors.toString(), log.errors.isEmpty())
    }

    @Test
    fun aRefusedSeasonPlaysTheEpisodeTheRequestHasAMadeUpCidOf() {
        val asked = serveSeason()
        val second = StandInId.of(377545)

        val reply = router(Region.TH).refused(request(aid = second, cid = second, extra = arrayOf("season_id" to "37738")))!!

        assertEquals("the cid says which, so the season is not asked for", listOf(mapOf("ep_id" to "377545")), asked.ids())
        assertEquals(listOf<Long?>(377545, second, second), reply.episodeIds())
        assertEquals(37738L, reply.business().message(18)!!.message(5)!!.varint(1))
    }

    @Test
    fun aRefusedSeasonPlaysTheEpisodeTheRequestHasTheVideoOf() {
        val asked = serveSeason()
        fun played(aid: Long, cid: Long) = router(Region.TH).refused(request(aid, cid, extra = arrayOf("season_id" to "37738")))!!.episodeIds()

        assertEquals("by cid", listOf<Long?>(377546, 120453316, 69497122), played(aid = 0, cid = 120453316))
        assertEquals("by aid", listOf<Long?>(377546, 120453316, 69497122), played(aid = 69497122, cid = 0))
        assertEquals("neither is of this season", listOf<Long?>(EPISODE, STAND_IN, STAND_IN), played(aid = 5, cid = 99))
        assertEquals(listOf("377546", "377546", "$EPISODE"), asked.mapNotNull { it.params["ep_id"] })
    }

    @Test
    fun anIdThatSeveralEpisodesShareDoesNotSayWhichOneToPlay() {
        fun second(aid: Long, cid: Long) = router(Region.TH).refused(request(aid, cid, extra = arrayOf("season_id" to "37738")))!!.episodeIds().first()

        serveSeason { index, episode -> episode.put("aid", 55).put("cid", 100 + index) }
        assertEquals("one aid for all", 377545L, second(aid = 55, cid = 101))
        serveSeason { index, episode -> episode.put("aid", 55 + index).put("cid", 101) }
        assertEquals("one cid for all", 377545L, second(aid = 56, cid = 101))
    }

    @Test
    fun theRefusalOfASeasonStandsWhenTheServerHasNone() {
        val servers = serve(Region.TH to RegionReply.Refused("啥都木有", byServer = true))

        assertNull(router(Region.TH).refused(request(extra = arrayOf("season_id" to "37738"))))
        assertEquals(1, servers.asked.size)
    }

    @Test
    fun aRefusedEpisodeHasThePlayersControlsButNoneThatActOnAnotherVideo() {
        serve(Region.TH to ok())
        val router = router(Region.TH)

        val madeUp = router.refused()!!.controls()
        assertTrue("subtitles, speed, quality, episodes, next", listOf(4L, 18L, 19L, 20L, 21L).all { madeUp[it] == true })
        assertTrue("like, coin, share, watch later", listOf(10L, 12L, 14L, 37L).none { it in madeUp })
        assertEquals("danmaku is on unless listed as off", false, madeUp[22])

        assertEquals("a real cid", true, router.refused(request(aid = 5, cid = 99))!!.controls()[22])
    }

    @Test
    fun theIdsOfTheRequestAreKept() {
        serve(Region.TH to ok())

        val reply = router(Region.TH).refused(request(aid = 5, cid = 99))!!

        assertEquals(listOf<Long?>(5, 99), listOf(reply.message(6)!!.varint(2), reply.message(6)!!.varint(3)))
        assertEquals(listOf<Long?>(99, 5), listOf(reply.business().message(18)!!.varint(2), reply.business().message(18)!!.varint(3)))
        assertEquals(Unlocked(Region.TH, EPISODE, seasonId = 0), RegionUnlock.unlocked(99))
    }

    @Test
    fun aRefusalByTheServerTooIsSaidInThePlayer() {
        val servers = serve(Region.TH to RegionReply.Refused("账号未登录", byServer = true))

        val reply = router(Region.HK, Region.TH).refused()!!

        val dialog = reply.startDialog()!!
        assertEquals("番剧地区解锁失败\n东南亚：账号未登录\n服务器可能需要账号密钥，可在设置中开启", dialog.message(3)!!.string(1))
        assertEquals(3L, dialog.varint(1))
        assertTrue(!dialog.has(4))
        assertEquals(2L, reply.message(6)!!.varint(1))
        assertTrue(!reply.message(1)!!.has(5))
        assertEquals("the reply is not asked for again", 1, servers.asked.size)
        assertNull(RegionUnlock.unlocked(STAND_IN))
    }

    @Test
    fun theRefusalStandsForAVideoAndWithoutASoutheastAsiaServer() {
        val servers = serve(Region.TH to ok(), Region.HK to ok())

        assertNull(router(Region.TH).refused(request(aid = 5, cid = 99, extra = emptyArray())))
        assertNull(router(Region.TH).refused(request(extra = arrayOf("ep_id" to ""))))
        assertNull(router(Region.HK, Region.TW).refused())
        assertEquals(0, servers.asked.size)
    }

    @Test
    fun anErrorThatIsNotAboutTheRegionStaysBilibilisOwn() {
        val servers = serve(Region.TH to ok())
        val call = router(Region.TH).prepareMoss(PLAY, request())!!

        for (code in listOf(6002003, -352, -412, -101, -500, -509, -400)) assertNull("$code", call.recover(code))
        assertEquals(0, servers.asked.size)
        assertNotNull(call.recover(-10403))
    }

    @Test
    fun aMadeUpCidIsNotSentToBilibili() {
        serve(Region.TH to ok())
        val router = router(Region.TH)

        val vod = ProtoMessage.parse(router.prepareMoss(PLAY, request(aid = STAND_IN, cid = STAND_IN))!!.request).message(1)!!
        assertTrue(!vod.has(1) && !vod.has(2))
        assertEquals(80L, vod.varint(3))

        val real = request(aid = 5, cid = 99)
        assertSame(real, router.prepareMoss(PLAY, real)!!.request)
    }

    @Test
    fun aSparseReplyStillPlays() {
        val sparse = JSONObject().put(
            "data",
            JSONObject().put(
                "video_info",
                JSONObject().put("dash_audio", JSONObject.NULL).put(
                    "stream_list",
                    JSONArray()
                        .put(JSONObject().put("stream_info", JSONObject().put("quality", 64)))
                        .put(JSONObject().put("dash_video", JSONObject().put("base_url", "https://v/lost")))
                        .put(
                            JSONObject().put("stream_info", JSONObject().put("quality", 32))
                                .put("dash_video", JSONObject().put("base_url", "https://v/32").put("backup_url", JSONObject.NULL)),
                        ),
                ),
            ),
        )
        serve(Region.TH to ok(sparse))

        val reply = router(Region.TH).refused()!!

        assertEquals(32L, reply.message(1)!!.varint(1))
        assertEquals(listOf("https://v/32"), reply.message(1)!!.messages(5).mapNotNull { it.message(2)?.string(1) })
        assertTrue(log.errors.toString(), log.errors.isEmpty())
    }

    @Test
    fun aReplyWithoutVideoIsAFailure() {
        for (body in listOf(JSONObject(), JSONObject().put("data", JSONObject.NULL), JSONObject().put("data", JSONObject().put("video_info", JSONObject())))) {
            serve(Region.TH to ok(body))
            assertEquals("番剧地区解锁失败\n东南亚：没有可播放的视频流", router(Region.TH).refused()!!.startDialog()!!.message(3)!!.string(1))
        }
    }

    @Test
    fun aRestrictedReplyIsAskedOfEachRegionInItsOwnWayAndTakesSoutheastAsiasStreams() {
        val restricted = ProtoMessage.edit(fixture(playViewDir, "area-limit.bin")) { reply ->
            reply.message(5)!!.message(2)!!.message(3)!!.message(18)!!.message(5)!!.setString(5, "番剧")
        }
        val servers = serve(Region.HK to RegionReply.Refused("地区限制！", byServer = true), Region.TH to ok())

        val edited = ProtoMessage.parse(router(Region.HK, Region.TH).prepareMoss(PLAY, request(extra = emptyArray()))!!.reply(restricted))

        assertNotNull(edited.message(1)!!.messages(5).single { it.message(1)!!.varint(1) == 32L }.message(2))
        assertNull(edited.startDialog())
        assertEquals(
            mapOf(Region.HK to "/pgc/player/api/playurl", Region.TH to "/intl/gateway/v2/ogv/playurl"),
            servers.asked.single().calls.associate { it.region to it.path },
        )
        assertEquals(
            mapOf(Region.HK to setOf("cid", "otype", "module"), Region.TH to setOf("s_locale")),
            servers.asked.single().calls.associate { it.region to it.params.keys - setOf("ep_id", "qn", "fnver", "fnval", "fourk", "platform", "mobi_app", "build") },
        )
        assertEquals(Unlocked(Region.TH, 285145, 28669), RegionUnlock.unlocked(120453316))
    }

    /** Only the reply the episode can then be played from ends the wait for the other regions. */
    @Test
    fun aReplyWithVideoOfTheRegionsOwnKindEndsTheWait() {
        val ends = LinkedHashMap<Region, List<Boolean>>()
        RegionUnlock.servers = object : RegionServers {
            override fun ask(calls: List<RegionCall>, timeoutMs: Long, first: Region?, all: Boolean, usable: (Region, RegionReply) -> Boolean): Map<Region, RegionReply> {
                val bilibili = ok(JSONObject(resourceText("region/playurl.json")))
                for (region in listOf(Region.HK, Region.TH)) {
                    ends[region] = listOf(bilibili, ok(), ok(JSONObject()), RegionReply.Refused("地区限制！")).map { usable(region, it) }
                }
                return emptyMap()
            }
        }

        router(Region.TH).refused()

        assertEquals(mapOf(Region.HK to listOf(true, false, false, false), Region.TH to listOf(false, true, false, false)), ends)
    }
}
