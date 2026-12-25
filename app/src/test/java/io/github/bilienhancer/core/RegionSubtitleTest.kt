package io.github.bilienhancer.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SUBTITLE_VIEW = "bilibili.subtitle.Subtitle/SubtitleView"
private const val CID = 30219063L
private const val NOT_FOUND = -404

class RegionSubtitleTest : RegionTest() {
    /** What Bilibili answered for ep183800: an empty `VideoSubtitle`. */
    private val none = proto { message(1) {} }

    private fun body() = JSONObject(resourceText("region/subtitle.json"))

    private fun JSONObject.subtitles() = getJSONObject("data").getJSONArray("subtitles")

    private fun request(preferred: String? = null) = proto {
        varint(1, 18520148)
        varint(2, CID)
        varint(3, 1)
        if (preferred != null) string(9, preferred)
    }

    private fun played(region: Region = Region.TH) = RegionUnlock.remember(CID, Unlocked(region, 183800, 4186))

    private fun ask(request: ByteArray = request(), reply: ByteArray = none): ByteArray =
        router(Region.TH).prepareMoss(SUBTITLE_VIEW, request)!!.reply(reply)

    private fun items(reply: ByteArray): List<ProtoMessage> = ProtoMessage.parse(reply).message(1)!!.messages(3)

    private fun languages(reply: ByteArray) = items(reply).map { it.string(3) }

    /** The language the player turns on: its first item with the main role. */
    private fun shown(reply: ByteArray) = items(reply).first { it.varint(11) == 1L }.string(3)

    @Test
    fun anUnlockedEpisodeGetsTheServersSubtitles() {
        played()
        val servers = serve(Region.TH to RegionReply.Ok(body()))
        RegionUnlock.build = 9240300

        val reply = ask()

        assertEquals(listOf("zh-Hans", "en", "th", "vi", "id", "ms"), languages(reply))
        assertEquals("zh-Hans", shown(reply))
        val first = items(reply).first()
        assertEquals(1615874127673L, first.varint(1))
        assertEquals("1615874127673", first.string(2))
        assertEquals("中文（简体）", first.string(4))
        assertEquals("${body().subtitles().getJSONObject(0).getString("url")}?sign=0", first.string(5))

        val asked = servers.asked.single()
        assertEquals("/intl/gateway/v2/app/subtitle", asked.path)
        assertEquals(
            mapOf("ep_id" to "183800", "s_locale" to "zh_SG", "platform" to "android", "mobi_app" to "bstar_a", "build" to "1080003"),
            asked.params,
        )
    }

    /** The server answers a request sent once more with less than the first, at times. */
    @Test
    fun aReplyWithoutSubtitlesIsNoAnswer() {
        played()
        val servers = serve(Region.TH to RegionReply.Ok(body()))
        ask()

        val usable = servers.asked.single().usable

        assertTrue(usable(Region.TH, RegionReply.Ok(body())))
        assertFalse(usable(Region.TH, RegionReply.of(200, """{"code":0,"data":{"subtitles":[]}}""")))
    }

    @Test
    fun theTokenInAUrlReachesTheServerAsItIs() {
        val url = "https://s-bstarstatic.akamaized.net/ogv/subtitle/1.json?hdnts=exp=1798115781~hmac=23a3"
        serve(Region.TH to RegionReply.Ok(body().apply { subtitles().getJSONObject(0).put("url", url) }))
        played()

        assertEquals("https://s-bstarstatic.akamaized.net/ogv/subtitle/1.json?sign=0&hdnts=exp=1798115781~hmac=23a3", items(ask()).first().string(5))
    }

    /** The app looks at the first `sign` of the query, and without a value there it adds the account's key. */
    @Test
    fun noUrlMakesTheAppAddTheAccountsKey() {
        val cases = mapOf(
            "https://a.com/1.json#cue" to "https://a.com/1.json?sign=0",
            "https://a.com/1.json#cue?sign=1" to "https://a.com/1.json?sign=0",
            "https://a.com/1.json?t=1#cue" to "https://a.com/1.json?sign=0&t=1",
            "https://a.com/1.json?sign" to "https://a.com/1.json?sign=0&sign",
            "https://a.com/1.json?%73ign&t=1" to "https://a.com/1.json?sign=0&%73ign&t=1",
            "https://a.com/1.json?" to "https://a.com/1.json?sign=0&",
        )
        played()
        for ((url, asked) in cases) {
            serve(Region.TH to RegionReply.Ok(body().apply { subtitles().getJSONObject(0).put("url", url) }))
            assertEquals(url, asked, items(ask()).first().string(5))
        }
    }

    /** The three replies are built apart, and the player carries the ids of one into the request of the next. */
    @Test
    fun anEpisodeOnlyKnownToTheServerGetsItsSubtitlesUnderTheIdsOfItsPage() {
        fun route(name: String, request: ByteArray, body: String): Router.MossCall {
            serve(Region.TH to RegionReply.of(200, resourceText("region/$body")))
            return router(Region.TH).prepareMoss(name, request)!!
        }
        val extra = proto { string(1, "ep_id"); string(2, "377544") }
        val page = route("${Viewunite.SERVICE}/View", proto { message(9, extra) }, "season-th-synthetic.json").recover(NOT_FOUND)!!
        val episode = ProtoMessage.parse(page).messages(Viewunite.ViewReply.TAB).flatMap { it.messages(Viewunite.Tab.TAB_MODULE) }
            .mapNotNull { it.message(Viewunite.TabModule.INTRODUCTION) }.flatMap { it.messages(Viewunite.IntroductionTab.MODULES) }
            .mapNotNull { it.message(Viewunite.Module.SECTION_DATA) }.flatMap { it.messages(Viewunite.SectionData.EPISODES) }.first()
        val aid = episode.varint(Viewunite.ViewEpisode.AID)!!
        val cid = episode.varint(Viewunite.ViewEpisode.CID)!!
        val play = proto { message(1) { varint(1, aid); varint(2, cid); varint(3, 80) }; message(4, extra) }
        route("${Playerunite.SERVICE}/PlayViewUnite", play, "playurl-th-synthetic.json").recover(NOT_FOUND)!!

        val reply = route(SUBTITLE_VIEW, proto { varint(1, aid); varint(2, cid) }, "subtitle.json").reply(none)

        assertEquals("zh-Hans", shown(reply))
        assertTrue(log.errors.toString(), log.errors.isEmpty())
    }

    @Test
    fun theLanguageLastPickedIsShownWhenThereIsOne() {
        played()
        serve(Region.TH to RegionReply.Ok(body()))

        assertEquals("en", shown(ask(request("en"))))
        assertEquals("zh-Hans", shown(ask(request("ja"))))
    }

    @Test
    fun aMachineTranslationSaysSo() {
        played()
        val body = body().apply { subtitles().getJSONObject(1).put("is_machine", true) }
        serve(Region.TH to RegionReply.Ok(body))

        assertEquals(listOf("中文（简体）", "English（机翻）"), items(ask()).take(2).map { it.string(4) })
    }

    @Test
    fun entriesWithoutAnAddressAreLeftOut() {
        played()
        val body = body().apply { subtitles().getJSONObject(0).put("url", JSONObject.NULL) }
        serve(Region.TH to RegionReply.Ok(body))

        val reply = ask()

        assertEquals("en", shown(reply))
        assertTrue("zh-Hans" !in languages(reply))
    }

    @Test
    fun bilibilisOwnSubtitlesStay() {
        played()
        val servers = serve(Region.TH to RegionReply.Ok(body()))
        val own = proto { message(1) { message(3) { string(3, "zh-CN") } } }

        assertSame(own, ask(reply = own))
        assertTrue(servers.asked.isEmpty())
    }

    @Test
    fun aServerWithoutSubtitlesChangesNothing() {
        played()
        val empty = JSONObject("""{"code":0,"data":{"suggest_key":"","subtitles":null}}""")

        for (answer in listOf(RegionReply.Ok(empty), RegionReply.Ok(JSONObject()), RegionReply.Refused("HTTP 412"))) {
            serve(Region.TH to answer)
            assertSame(none, ask())
        }
    }

    @Test
    fun aRefusedCallIsAnsweredWithTheServersSubtitlesAskedOnce() {
        played()
        val servers = serve(Region.TH to RegionReply.Ok(body()))
        val exchange = router(Region.TH).prepareMoss(SUBTITLE_VIEW, request())!!

        assertEquals("zh-Hans", shown(exchange.recover(NOT_FOUND)!!))
        assertEquals(1, servers.asked.size)

        serve(Region.TH to RegionReply.Refused("HTTP 412"))
        assertNull(router(Region.TH).prepareMoss(SUBTITLE_VIEW, request())!!.recover(NOT_FOUND))
    }

    @Test
    fun onlyTheRegionThatPlayedTheEpisodeIsAsked() {
        val servers = serve(Region.TH to RegionReply.Ok(body()))
        assertSame("not unlocked", none, ask())

        played(Region.HK)
        assertSame("no server for its region", none, ask())
        router(Region.HK, Region.TH).prepareMoss(SUBTITLE_VIEW, request())!!.reply(none)

        assertEquals(setOf(Region.HK), servers.asked.single().regions)
    }
}
