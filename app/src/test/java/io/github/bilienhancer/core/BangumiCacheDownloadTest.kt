package io.github.bilienhancer.core

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val PLAY = "bilibili.app.playerunite.v1.Player/PlayViewUnite"
private const val SECTIONS = "bilibili.pgc.gateway.view.v1.View/SeasonSectionsForCache"
private const val AREA_REFUSED = 6002003
private const val CID = 120453316L

class BangumiCacheDownloadTest : RegionTest() {
    private fun hk() = RegionReply.Ok(JSONObject(resourceText("region/playurl.json")))

    private fun th(change: (JSONObject) -> Unit = {}) = RegionReply.Ok(JSONObject(resourceText("region/playurl-th-synthetic.json")).also(change))

    private fun router(server: Region, cache: Boolean = true, unlock: Boolean = true) =
        router(server, booleans = mapOf(Features.BANGUMI_CACHE to cache, Features.REGION_UNLOCK to unlock))

    private fun request(download: Long = 1, aid: Long = 5, cid: Long = CID, episode: String? = "11") = proto {
        message(1) {
            varint(1, aid)
            varint(2, cid)
            varint(3, 112)
            if (download > 0) varint(6, download)
        }
        if (episode != null) message(4) { string(1, "ep_id"); string(2, episode) }
    }

    private fun Router.refused(request: ByteArray, code: Int = AREA_REFUSED) = prepareMoss(PLAY, request)?.recover(code)?.let(ProtoMessage::parse)

    /** Bilibili's reply to a player, with a stream unless it only gives a [preview], which is an MP4. */
    private fun played(preview: Boolean = false, type: String = "PGCAnyModel") = proto {
        message(1) { message(5) { message(1) { varint(1, 80) }; message(if (preview) 3 else 2) { string(1, "https://v/80") } } }
        message(5) { string(1, "type.googleapis.com/$type") }
        message(6) { varint(1, 2); if (preview) varint(9, 1) }
    }

    /** What the app gets for [request] once Bilibili refused it, and what was sent to Bilibili again, which answers [reply]. */
    private fun Router.sentAgain(request: ByteArray, reply: ByteArray?, code: Int = AREA_REFUSED): Pair<ByteArray?, List<ProtoMessage>> {
        val sent = ArrayList<ProtoMessage>()
        return prepareMoss(PLAY, request)?.recover(code) { sent += ProtoMessage.parse(it); reply } to sent
    }

    @Test
    fun aRefusedDownloadIsAskedForAsPlaybackWithoutRegionUnlock() {
        val router = router(Region.HK, unlock = false)
        for (download in listOf(1L, 2L)) {
            val (reply, sent) = router.sentAgain(request(download), played())
            assertArrayEquals(played(), reply)
            assertArrayEquals(request(download = 0), sent.single().toByteArray())
        }
    }

    @Test
    fun onlyARefusedDownloadIsSentAgain() {
        val off = router(Region.HK, cache = false, unlock = false)
        val on = router(Region.HK, unlock = false)
        val calls = mapOf(
            "switched off" to off.sentAgain(request(), played()),
            "playback" to on.sentAgain(request(download = 0), played()),
            "another refusal" to on.sentAgain(request(), played(), code = -404),
        )
        for ((name, call) in calls) {
            assertNull(name, call.first)
            assertEquals(name, 0, call.second.size)
        }
    }

    /** Saved, a preview would pass for the whole episode. */
    @Test
    fun aPlaybackReplyWithoutTheWholeEpisodeLeavesTheRefusal() {
        val router = router(Region.HK, unlock = false)
        val replies = mapOf(
            "refused again" to null,
            "preview" to played(preview = true),
            "no streams" to proto { message(5) { string(1, "type.googleapis.com/PGCAnyModel") } },
            "not a season" to played(type = "UGCAnyModel"),
        )
        for ((name, reply) in replies) assertNull(name, router.sentAgain(request(), reply).first)
    }

    @Test
    fun aServerIsAskedOnlyWhenBilibiliHasNothingToPlay() {
        val servers = serve(Region.HK to hk())
        val router = router(Region.HK)

        assertArrayEquals(played(), router.sentAgain(request(), played()).first)
        assertEquals(0, servers.asked.size)
        assertTrue(ProtoMessage.parse(router.sentAgain(request(), played(preview = true)).first!!).message(1)!!.has(5))
        assertEquals(1, servers.asked.size)
    }

    private fun Router.openSheet() = prepareMoss(SECTIONS, proto { varint(2, 37738) })!!
        .reply(proto { message(1) { message(7) { varint(1, 11); varint(8, 5); varint(14, CID) } } })

    @Test
    fun aRefusedDownloadGetsStreamsOnlyWithBothSwitchesOn() {
        for ((cache, unlock) in listOf(true to false, false to true, false to false)) {
            val servers = serve(Region.HK to hk())
            assertNull("cache=$cache unlock=$unlock", router(Region.HK, cache, unlock).refused(request()))
            assertEquals(0, servers.asked.size)
        }
        val servers = serve(Region.HK to hk())
        assertTrue(router(Region.HK).refused(request())!!.message(1)!!.has(5))
        assertEquals("11", servers.asked.single().params["ep_id"])
    }

    @Test
    fun aRefusedEpisodeListAsksAServerOnlyWithBothSwitchesOn() {
        for ((cache, unlock) in listOf(true to false, false to true, false to false)) {
            val servers = serve(Region.TH to th())
            assertNull(router(Region.TH, cache, unlock).prepareMoss(SECTIONS, proto { varint(2, 37738) })?.recover(-404))
            assertEquals(0, servers.asked.size)
        }
    }

    @Test
    fun theQualitiesInTheSheetAreAskedByTheVideoAlone() {
        val servers = serve(Region.HK to hk())
        val router = router(Region.HK)
        val qualities = request(download = 2, episode = null)
        assertNull(router.refused(qualities))
        router.openSheet()

        assertNotNull(router.refused(qualities))
        assertEquals("11", servers.asked.single().params["ep_id"])
        assertNull("another video", router.refused(request(download = 2, aid = 6, episode = null)))
    }

    /** The sheet has qualities of its own to offer after a refusal, and crashes on a reply that lists none. */
    @Test
    fun aRefusalStandsWhenNoServerHasTheVideo() {
        for (download in listOf(1L, 2L)) {
            val servers = serve(Region.HK to RegionReply.Refused("没有", byServer = true))
            assertNull("download=$download", router(Region.HK).refused(request(download)))
            assertEquals(1, servers.asked.size)
        }
    }

    @Test
    fun theSheetChangesNothingAboutPlaying() {
        val servers = serve(Region.TH to th())
        val router = router(Region.TH)
        router.openSheet()

        assertNull(router.refused(request(download = 0, episode = null), -404))
        assertNull(router.refused(request(download = 0)))
        assertEquals(0, servers.asked.size)
    }

    @Test
    fun askingForQualitiesKeepsWhatIsKnownOfTheEpisodeOnScreen() {
        serve(Region.HK to hk())
        val playing = Unlocked(Region.TW, 11, 37738)
        RegionUnlock.remember(CID, playing)
        val call = router(Region.HK).prepareMoss(PLAY, request(download = 2))!!

        call.reply(fixture("bilibili.app.playerunite.v1.Player_PlayViewUnite", "plain.bin"))
        assertEquals(playing, RegionUnlock.unlocked(CID))
        call.recover(AREA_REFUSED)
        assertEquals(playing, RegionUnlock.unlocked(CID))
    }

    /** With a member's account a server gives these a URL. */
    @Test
    fun southeastAsianDownloadsUseTheSameAvailableStreamsAsPlayback() {
        fun answered(download: Long, code: Int): ProtoMessage {
            serve(Region.TH to th { body ->
                body.getJSONObject("data").getJSONObject("video_info").getJSONArray("stream_list").getJSONObject(0)
                    .getJSONObject("dash_video").put("base_url", "https://v/112")
            })
            return router(Region.TH).refused(request(download), code)!!
        }

        assertEquals(112L, answered(download = 0, code = -404).message(1)!!.varint(1))
        val saved = answered(download = 1, code = AREA_REFUSED)
        val vod = saved.message(1)!!
        assertEquals(112L, vod.varint(1))
        val stream = vod.messages(5).single { it.message(1)!!.varint(1) == 112L }
        assertEquals("https://v/112", stream.message(2)!!.string(1))
    }

    @Test
    fun aListedQualityWithoutAUrlIsNotSelectedForDownload() {
        serve(Region.TH to th())
        val vod = router(Region.TH).refused(request())!!.message(1)!!
        assertEquals(32L, vod.varint(1))
        assertFalse(vod.messages(5).any { it.message(1)!!.varint(1) == 112L && it.has(2) })
    }

    @Test
    fun southeastAsianMembershipBadgesDoNotExcludeEpisodesFromTheList() {
        serve(Region.TH to RegionReply.Ok(JSONObject(resourceText("region/season-th-synthetic.json")).getJSONObject("result")))
        val sections = ProtoMessage.parse(router(Region.TH).prepareMoss(SECTIONS, proto { varint(2, 37738) })!!.recover(-404)!!).messages(1)

        val downloadable = sections.flatMap { it.messages(7) }.associate { it.varint(1) to (it.message(22)?.bool(1) == true) }
        assertEquals(true, downloadable[377545L])
        assertEquals(true, downloadable[377544L])
    }
}
