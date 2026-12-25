package io.github.bilienhancer.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val PLAY = "bilibili.app.playerunite.v1.Player/PlayViewUnite"
private const val SEARCH = "bilibili.polymer.app.search.v1.Search/SearchByType"
private const val VIEW = "bilibili.app.viewunite.v1.View/View"
private const val SUBTITLES = "bilibili.subtitle.Subtitle/SubtitleView"
private const val PANEL = "bilibili.app.playerunite.v1.Player/PlayHalfChannels"
private const val SEASON = 28669L

class RegionUnlockTest : RegionTest() {
    private val restricted = fixture(playViewDir, "area-limit.bin")

    private fun playurl() = JSONObject(resourceText("region/playurl.json"))

    private fun ok(body: JSONObject = playurl()) = RegionReply.Ok(body)

    private fun playRequest(qn: Int = 80, download: Int = 0, codec: Int = 0) = proto {
        message(1) {
            varint(1, 69497122)
            varint(2, 120453316)
            varint(3, qn.toLong())
            if (download > 0) varint(6, download.toLong())
            if (codec > 0) varint(9, codec.toLong())
        }
    }

    private fun Router.play(request: ByteArray = playRequest(), reply: ByteArray = restricted): ByteArray =
        prepareMoss(PLAY, request)!!.reply(reply)

    private fun restrictedTo(title: String): ByteArray = ProtoMessage.edit(restricted) { reply ->
        reply.message(5)!!.message(2)!!.message(3)!!.message(18)!!.message(5)!!.setString(5, title)
    }

    private fun ByteArray.message() = ProtoMessage.parse(this)

    private fun ByteArray.vod() = message().message(1)!!

    private fun ByteArray.pgc() = message().message(5)!!.message(2)!!

    private fun ByteArray.dialogMapKeys() = message().message(9)!!.messages(1).map { it.string(1) }

    private fun ByteArray.streams(): Map<Int, ProtoMessage> =
        vod().messages(5).associateBy { it.message(1)!!.varint(1)!!.toInt() }

    private fun ByteArray.videoCodecs(): Map<Int, Long?> =
        streams().filterValues { it.has(2) }.mapValues { it.value.message(2)!!.varint(4) }

    @Test
    fun aRestrictedReplyBecomesPlayableAndItsDialogsAreGone() {
        val servers = serve(Region.HK to ok())
        RegionUnlock.build = 9240300

        val edited = router(Region.HK).play()

        val body = playurl()
        val vod = edited.vod()
        assertEquals(32L, vod.varint(1))
        assertEquals("flv480", vod.string(2))
        assertEquals(240372L, vod.varint(3))
        assertEquals(7L, vod.varint(4))
        assertTrue("the volume block is kept", vod.has(8))
        assertEquals(listOf(125, 112, 80, 64, 32, 16), edited.streams().keys.toList())
        assertEquals(mapOf(32 to 7L, 16 to 7L), edited.videoCodecs())

        val video = edited.streams().getValue(32).message(2)!!
        val source = body.getJSONObject("dash").getJSONArray("video").getJSONObject(1)
        assertEquals(source.getString("base_url"), video.string(1))
        assertEquals(2, video.strings(2).size)
        assertEquals(668072L, video.varint(3))
        assertEquals(source.getString("md5"), video.string(5))
        assertEquals(20062138L, video.varint(6))
        assertEquals(30280L, video.varint(7))
        assertEquals("23.810", video.string(9))
        assertEquals(852L, video.varint(10))
        assertEquals(480L, video.varint(11))

        val audio = vod.messages(6)
        assertEquals(listOf(30216L, 30280L, 30232L), audio.map { it.varint(1) })
        assertTrue(audio.all { !it.string(2).isNullOrEmpty() && it.strings(3).size == 2 })

        val info = edited.streams().getValue(112).message(1)!!
        assertEquals("hdflv2", info.string(2))
        assertEquals("高清 1080P+", info.string(3))
        assertEquals(true, info.bool(6))
        assertEquals(true, info.bool(7))
        assertEquals("1080P 高码率", info.string(11))
        assertEquals("1080P", info.string(12))
        assertEquals("高码率", info.string(13))

        val viewInfo = edited.pgc().message(5)!!
        assertTrue(!viewInfo.has(1) && !viewInfo.has(5) && !viewInfo.has(11))
        assertTrue("start_playing" !in edited.dialogMapKeys())
        assertNull(edited.pgc().message(3)!!.varint(1))

        val asked = servers.asked.single()
        assertEquals(setOf(Region.HK), asked.regions)
        assertEquals("/pgc/player/api/playurl", asked.path)
        assertEquals(
            mapOf(
                "ep_id" to "285145", "cid" to "120453316", "qn" to "80", "fnver" to "0", "fnval" to "4048", "fourk" to "1",
                "otype" to "json", "module" to "pgc", "platform" to "android", "mobi_app" to "android", "build" to "9240300",
            ),
            asked.params,
        )
        assertTrue(log.errors.toString(), log.errors.isEmpty())
    }

    @Test
    fun aReplyThatIsNotRestrictedStaysAsItIsAndAsksNobody() {
        val servers = serve(Region.HK to ok())
        val router = router(Region.HK)
        val plain = fixture(playViewDir, "plain.bin")
        val paywalled = ProtoMessage.edit(restricted) { it.message(5)!!.message(2)!!.message(5)!!.message(1)!!.setString(3, "pay") }

        assertSame(plain, router.play(reply = plain))
        assertSame(paywalled, router.play(reply = paywalled))
        assertNull(router.prepareMoss(PLAY, playRequest(download = 1))!!.recover(6002003))
        assertSame(restricted, router.play(playRequest(download = 1)))
        assertEquals(0, servers.asked.size)
    }

    @Test
    fun withNoServerSetTheReplyStaysAsItIs() {
        val servers = serve()
        assertSame(restricted, router().play())
        assertEquals(0, servers.asked.size)
    }

    /** The one text both dialogs show. */
    private fun ByteArray.failure(): String? {
        val pgc = pgc().message(5)!!.message(1)!!
        val player = message().message(9)!!.messages(1).single { it.string(1) == "start_playing" }.message(2)!!
        assertTrue(!pgc.has(7) && !player.has(4))
        assertEquals(pgc.message(6)!!.string(1), player.message(3)!!.string(1))
        return pgc.message(6)!!.string(1)
    }

    @Test
    fun aFailureShowsEachRegionsReasonInBothDialogs() {
        serve(Region.HK to RegionReply.Refused("地区限制！", byServer = true))

        val edited = router(Region.HK, Region.TW).play()

        assertEquals("番剧地区解锁失败\n香港/澳门：地区限制！\n台湾：请求超时\n服务器可能需要账号密钥，可在设置中开启", edited.failure())
        val dialog = edited.pgc().message(5)!!.message(1)!!
        assertEquals("area_limit", dialog.string(3))
        assertEquals("#C9CCD0", dialog.message(6)!!.string(2))
        assertTrue(!edited.vod().has(5))
    }

    @Test
    fun aNetworkFailureDoesNotSuggestSendingTheCredential() {
        serve(Region.HK to RegionReply.Refused("网络错误"))

        assertEquals("番剧地区解锁失败\n香港/澳门：网络错误", router(Region.HK).play().failure())
    }

    @Test
    fun theCredentialHintIsLeftOutOnceTheCredentialIsSent() {
        serve(Region.HK to RegionReply.Refused("地区限制！", byServer = true))

        val edited = router(Region.HK, booleans = mapOf(regionCredential.key to true)).play()

        assertEquals("番剧地区解锁失败\n香港/澳门：地区限制！", edited.failure())
    }

    @Test
    fun aServerWithoutPlayableVideoCountsAsAFailure() {
        val empty = playurl().apply { getJSONObject("dash").put("video", JSONArray()) }
        serve(Region.HK to ok(empty))

        val edited = router(Region.HK, booleans = mapOf(regionCredential.key to true)).play()

        assertEquals("番剧地区解锁失败\n香港/澳门：没有可播放的视频流", edited.failure())
        assertTrue(!edited.vod().has(5))
    }

    /** What a server gives an account without 大会员 for a members-only episode: a one-minute MP4 and no DASH. */
    @Test
    fun aMembersOnlyPreviewSaysSo() {
        val preview = playurl().put("is_preview", 1).put("type", "MP4").apply { remove("dash") }
        serve(Region.HK to ok(preview))

        assertEquals("番剧地区解锁失败\n香港/澳门：只有预览，可能需要大会员\n服务器可能需要账号密钥，可在设置中开启", router(Region.HK).play().failure())
    }

    @Test
    fun aPreviewDoesNotStandInForTheEpisodeAnotherRegionHas() {
        val preview = ok(playurl().put("is_preview", 1))
        val ends = ArrayList<Boolean>()
        RegionUnlock.servers = object : RegionServers {
            override fun ask(calls: List<RegionCall>, timeoutMs: Long, first: Region?, all: Boolean, usable: (Region, RegionReply) -> Boolean): Map<Region, RegionReply> {
                listOf(preview, ok()).mapTo(ends) { usable(Region.HK, it) }
                return linkedMapOf(Region.HK to preview, Region.TW to ok(playurl().put("timelength", 1000)))
            }
        }

        assertEquals(1000L, router(Region.HK, Region.TW).play().vod().varint(3))
        assertEquals(listOf(false, true), ends)
        assertEquals(Region.TW, RegionUnlock.unlocked(120453316)?.region)

        serve(Region.HK to preview)
        assertEquals("番剧地区解锁失败\n香港/澳门：只有预览，可能需要大会员\n服务器可能需要账号密钥，可在设置中开启", router(Region.HK).play().failure())
    }

    @Test
    fun whatIsNoEpisodeToPlayDoesNotStandInForTheOneAnotherRegionHas() {
        val unplayable = mapOf(
            "a preview" to playurl().put("is_preview", true),
            "no address" to playurl().apply {
                getJSONObject("dash").put("video", JSONArray().put(JSONObject().put("id", 32).put("base_url", "unavailable")))
            },
        )
        val played = unplayable.mapValues { (_, body) ->
            serve(Region.HK to ok(body), Region.TW to ok())
            router(Region.HK, Region.TW).play()
            RegionUnlock.unlocked(120453316)?.region
        }

        assertEquals(unplayable.mapValues { Region.TW }, played)
    }

    @Test
    fun aQualityListedAgainIsShownOnce() {
        val body = playurl().apply {
            val formats = getJSONArray("support_formats")
            for (format in formats.objects()) repeat(20) { formats.put(format) }
        }
        serve(Region.HK to ok(body))

        val listed = router(Region.HK).play().vod().messages(5).map { it.message(1)!!.varint(1) }

        assertEquals(listOf<Long?>(125, 112, 80, 64, 32, 16), listed)
    }

    /** What Bilibili sends once it plays the restricted episode itself, with [content] as the field of its stream. */
    private fun bilibiliPlays(content: Int): ByteArray = ProtoMessage.edit(restricted) { reply ->
        reply.message(5)!!.message(2)!!.remove(5)
        reply.message(1)!!.addMessage(5, proto { message(1) { varint(1, 80) }; message(content) { string(1, "https://v/80") } })
    }

    @Test
    fun anEpisodeBilibiliPlaysItselfAgainGetsNothingFromTheServer() {
        val cid = 120453316L
        // Its request may name no video, and the reply then says which it is.
        val requests = listOf(playRequest(), proto { message(1) { varint(3, 80) } })
        for (request in requests) for (content in listOf(2, 3, 4)) {
            RegionUnlock.forget()
            val servers = serve(Region.TW to ok())
            val router = router(Region.HK, Region.TW)
            router.play()
            val reply = bilibiliPlays(content)

            assertSame(reply, router.play(request, reply))

            val empty = ByteArray(0)
            assertSame(empty, router.prepareMoss(SUBTITLES, proto { varint(2, cid) })!!.reply(empty))
            assertSame(empty, router.prepareMoss(PANEL, proto { varint(2, cid) })!!.reply(empty))
            assertEquals(1, servers.asked.size)

            router.play()
            assertEquals("the region is still known", Region.TW, servers.asked.last().first)
            assertEquals(Region.TW, RegionUnlock.unlocked(cid)?.region)
        }
    }

    @Test
    fun aReplyWithoutVideoLeavesTheEpisodeWithTheServer() {
        serve(Region.HK to ok())
        val router = router(Region.HK)
        router.play()
        val listedOnly = ProtoMessage.edit(bilibiliPlays(2)) { it.message(1)!!.messages(5).single().remove(2) }

        for (reply in listOf(ByteArray(0), fixture(playViewDir, "plain.bin"), listedOnly)) {
            assertSame(reply, router.play(reply = reply))
            assertEquals(Region.HK, RegionUnlock.unlocked(120453316)?.region)
        }
    }

    @Test
    fun theDefaultRegionIsAskedFirstUntilAnotherOnePlayedTheEpisode() {
        val servers = serve(Region.TW to ok())
        val router = router(Region.HK, Region.TW, ints = mapOf(regionDefault.key to 1))

        router.play()
        router.play()

        assertEquals(listOf<Region?>(Region.HK, Region.TW), servers.asked.map { it.first })
        assertEquals(Unlocked(Region.TW, 285145, SEASON), RegionUnlock.unlocked(120453316))
    }

    @Test
    fun theNextEpisodeIsAskedFirstOfTheRegionThatPlayedTheSeason() {
        val servers = serve(Region.TW to ok())
        val router = router(Region.HK, Region.TW)
        val next = ProtoMessage.edit(restricted) { reply ->
            reply.message(5)!!.message(2)!!.message(3)!!.message(18)!!.run {
                setVarint(1, 285146)
                setVarint(2, 120453317)
            }
        }

        router.play()
        router.play(reply = next)

        assertEquals(listOf(null, Region.TW), servers.asked.map { it.first })
        assertEquals(listOf<String?>("285145", "285146"), servers.asked.map { it.params["ep_id"] })
    }

    @Test
    fun theFirstRegionWithPlayableVideoWins() {
        val fromTaiwan = playurl().put("timelength", 1000)
        serve(Region.HK to RegionReply.Refused("地区限制！", byServer = true), Region.TW to ok(fromTaiwan))

        assertEquals(1000L, router(Region.HK, Region.TW).play().vod().varint(3))
    }

    @Test
    fun aTitleIsAskedOnlyOfTheRegionsItsNoteNames() {
        val cases = mapOf(
            "番剧（僅限台灣地區）" to setOf(Region.TW),
            "番剧（僅限港澳台地區）" to setOf(Region.HK, Region.TW),
            "番剧（僅限港澳地區）" to setOf(Region.HK),
            "番剧（仅限中国大陆）" to setOf(Region.CN),
            "天台的大陆" to setOf(Region.CN, Region.HK, Region.TW),
        )
        for ((title, regions) in cases) {
            val servers = serve()
            router(Region.CN, Region.HK, Region.TW).play(reply = restrictedTo(title))
            assertEquals(title, regions, servers.asked.single().regions)
        }
    }

    @Test
    fun aTitleWhoseRegionHasNoServerNamesItWithoutAsking() {
        val servers = serve()

        val edited = router(Region.CN, Region.HK).play(reply = restrictedTo("番剧（僅限台灣地區）"))

        assertEquals("番剧地区解锁失败\n台湾：未设置解析服务器", edited.failure())
        assertEquals(0, servers.asked.size)
    }

    @Test
    fun aMemberQualityWithAStreamIsAvailableForPlaybackAndDownload() {
        val body = playurl()
        body.getJSONObject("dash").getJSONArray("video").put(
            JSONObject().put("id", 112).put("codecid", 7).put("base_url", "https://v/112"),
        )
        serve(Region.HK to ok(body))
        val router = router(Region.HK, booleans = mapOf(Features.BANGUMI_CACHE to true, Features.VIDEO_QUALITY to false))

        for (download in 0..2) {
            val edited = router.play(playRequest(qn = 112, download = download))
            assertEquals(112L, edited.vod().varint(1))
            val stream = edited.streams().getValue(112)
            assertEquals("https://v/112", stream.message(2)!!.string(1))
            assertNull(stream.message(1)!!.bool(6))
            assertEquals(true, stream.message(1)!!.bool(14))
            assertEquals(true, edited.streams().getValue(125).message(1)!!.bool(6))
        }
    }

    @Test
    fun aQualityTheServerHeldBackGetsNoStream() {
        serve(Region.HK to ok())

        val edited = router(Region.HK).play(playRequest(qn = 112))

        val vipOnly = edited.streams().getValue(112)
        assertEquals(true, vipOnly.message(1)!!.bool(6))
        assertTrue(!vipOnly.has(2))
        assertEquals(32L, edited.vod().varint(1))
    }

    @Test
    fun theQualityIsTheHighestPlayableUpToTheRequestedOne() {
        serve(Region.HK to ok(playurl().put("quality", 16)))
        val router = router(Region.HK)
        // Videos exist for 32 and 16 only. A request for 0 takes the server's own quality.
        val cases = mapOf(127 to 32L, 32 to 32L, 16 to 16L, 6 to 16L, 0 to 16L)
        for ((requested, chosen) in cases) {
            assertEquals("qn=$requested", chosen, router.play(playRequest(qn = requested)).vod().varint(1))
        }
    }

    @Test
    fun oneCodecServesEveryQualityWhenOneCoversThemAll() {
        fun codecs(body: JSONObject, preferred: Int): Pair<Long?, Map<Int, Long?>> {
            serve(Region.HK to ok(body))
            val edited = router(Region.HK).play(playRequest(codec = preferred))
            return edited.vod().varint(4) to edited.videoCodecs()
        }

        fun videos(vararg entries: Pair<Int, Int>) = playurl().apply {
            val video = JSONArray()
            for ((id, codec) in entries) video.put(JSONObject().put("id", id).put("codecid", codec).put("base_url", "https://v/$id-$codec"))
            getJSONObject("dash").put("video", video)
        }

        assertEquals("the preferred H265", 12L to mapOf(32 to 12L, 16 to 12L), codecs(playurl(), 2))
        assertEquals("no AV1, so the server's", 7L to mapOf(32 to 7L, 16 to 7L), codecs(videos(32 to 7, 32 to 12, 16 to 7, 16 to 12), 3))
        assertEquals(
            "H265 is missing at 16, so the server's",
            7L to mapOf(32 to 7L, 16 to 7L),
            codecs(videos(32 to 7, 32 to 12, 16 to 7), 2),
        )
        assertEquals(
            "none covers both, so each takes its first",
            12L to mapOf(32 to 12L, 16 to 7L),
            codecs(videos(32 to 12, 16 to 7), 0),
        )
    }

    @Test
    fun videoQualityPicksFromTheStreamsTheServerFilled() {
        serve(Region.HK to ok())
        val lockedTo360 = mapOf(VideoQuality.half.key to 11)
        val router = router(Region.HK, booleans = mapOf(Features.VIDEO_QUALITY to true), ints = lockedTo360)

        assertEquals(16L, router.play().vod().varint(1))
    }

    private fun ByteArray.episodes(): Map<Long?, ProtoMessage> = introductionTabs(message())
        .flatMap { it.messages(2) }.mapNotNull { it.message(12) }.flatMap { it.messages(7) }.associateBy { it.varint(1) }

    @Test
    fun aRestrictedSeasonsEpisodesLoseTheMarkThatHidesTheirComments() {
        val page = fixture("bilibili.app.viewunite.v1.View_View", "area-limit.bin")
        assertEquals(listOf(true, true), page.episodes().values.map { it.message(22)?.bool(7) })

        val edited = router().prepareMoss(VIEW, byteArrayOf())!!.reply(page)

        assertEquals(setOf(183799L, 183800L), edited.episodes().keys)
        assertTrue(edited.episodes().values.none { it.message(22)?.bool(7) == true })
        assertEquals("the comments are looked up by aid", 18281381L, edited.episodes().getValue(183799).varint(8))
    }

    @Test
    fun anUnrestrictedDetailPageStaysAsItIs() {
        val page = fixture("bilibili.app.viewunite.v1.View_View", "plain-1.bin")

        assertSame(page, router().prepareMoss(VIEW, byteArrayOf())!!.reply(page))
    }

    private fun searchRequest(type: Long = 7, next: String = "") = proto {
        varint(1, type)
        string(2, "香蕉喵")
        message(7) {
            varint(1, 20)
            if (next.isNotEmpty()) string(2, next)
        }
    }

    private fun official(vararg seasons: Long) = proto {
        varint(1, 1)
        for (season in seasons) {
            message(6) {
                string(1, "bilibili://official/$season")
                message(38) {
                    string(1, "官方 $season")
                    varint(20, season)
                }
            }
        }
    }

    private fun found(vararg seasons: Long) = RegionReply.Ok(
        JSONObject().put(
            "data",
            JSONObject().put(
                "items",
                JSONArray(seasons.map { JSONObject().put("season_id", it).put("uri", "https://www.bilibili.com/bangumi/play/ss$it").put("title", "区 $it") }),
            ),
        ),
    )

    private fun ByteArray.seasons(): List<Long?> = message().messages(6).map { it.message(38)!!.varint(20) }

    @Test
    fun searchInterleavesByRankAndDropsSeasonsAlreadyThere() {
        val servers = serve(Region.HK to found(11, 2, 13), Region.TW to found(21, 11, 23))
        val reply = official(1, 2)

        val edited = router(Region.HK, Region.TW).prepareMoss(SEARCH, searchRequest())!!.reply(reply)

        assertEquals(listOf<Long?>(1, 11, 21, 2, 13, 23), edited.seasons())
        val items = edited.message().messages(6)
        val before = reply.message().messages(6)
        assertArrayEquals(before[0].toByteArray(), items[0].toByteArray())
        assertArrayEquals(before[1].toByteArray(), items[3].toByteArray())
        assertEquals(1L, edited.message().varint(1))
        assertEquals("/x/v2/search/type", servers.asked.single().path)
        assertEquals(
            mapOf(
                "keyword" to "香蕉喵", "type" to "7", "pn" to "1", "ps" to "20", "highlight" to "1",
                "platform" to "android", "mobi_app" to "android",
            ),
            servers.asked.single().params,
        )
    }

    @Test
    fun aServersSeasonArrivesAsABangumiCard() {
        val body = JSONObject(resourceText("region/search.json"))
        serve(Region.HK to RegionReply.Ok(body))

        val edited = router(Region.HK).prepareMoss(SEARCH, searchRequest(type = 8))!!.reply(official())

        val source = body.getJSONObject("data").getJSONArray("items")
        val items = edited.message().messages(6)
        assertEquals(source.length(), items.size)
        val item = items.first()
        assertEquals("https://www.bilibili.com/bangumi/play/ss28589/", item.string(1))
        assertEquals("the detail page", "https://www.bilibili.com/bangumi/play/ss28589?story_mode=0", item.message(38)!!.message(27)!!.string(2))
        assertEquals("28222687", item.string(2))
        assertEquals("bangumi", item.string(3))
        assertEquals("media_bangumi", item.string(4))

        val card = item.message(38)!!
        assertEquals(source.getJSONObject(0).getString("title"), card.string(1))
        assertEquals(source.getJSONObject(0).getString("cover"), card.string(2))
        assertEquals(28589L, card.varint(20))
        assertEquals(648L, card.varint(10))
        assertEquals(1569859200L, card.varint(14))
        val rating = proto { fixed64(9, java.lang.Double.doubleToLongBits(9.6)) }
        assertTrue("rating is a double", card.toByteArray().toList().windowed(rating.size).any { it == rating.toList() })
        assertEquals(listOf("1", "2"), card.messages(16).map { it.string(3) })
        assertEquals("立即观看", card.message(27)!!.string(1))
        assertEquals("大会员", card.messages(24).single().string(1))
        assertEquals("会员", card.messages(26).first().messages(5).single().string(1))
        assertEquals(mapOf("0" to "追番", "1" to "已追番"), card.message(30)!!.messages(2).associate { it.string(1)!! to it.string(2)!! })
        assertEquals(2L, card.message(31)!!.varint(8))
        assertTrue(log.errors.toString(), log.errors.isEmpty())
    }

    @Test
    fun searchLeavesLaterPagesAndOtherTabsAlone() {
        val servers = serve(Region.HK to found(11))
        val router = router(Region.HK)
        val reply = official(1)

        assertSame(reply, router.prepareMoss(SEARCH, searchRequest(next = "page2"))!!.reply(reply))
        assertSame(reply, router.prepareMoss(SEARCH, searchRequest(type = 2))!!.reply(reply))
        assertEquals(0, servers.asked.size)
    }

    @Test
    fun searchKeepsTheReplyWhenEveryRegionRefusesOrHasNothingNew() {
        val reply = official(1)
        serve(Region.HK to RegionReply.Refused("地区限制！", byServer = true))
        assertSame(reply, router(Region.HK).prepareMoss(SEARCH, searchRequest())!!.reply(reply))

        serve(Region.HK to found(1))
        assertSame(reply, router(Region.HK).prepareMoss(SEARCH, searchRequest())!!.reply(reply))
    }
}
