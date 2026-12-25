package io.github.bilienhancer.core

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewAdTest : ViewuniteTest() {
    private val view = edit(viewAd, "View")
    private val promotionTypes = setOf(18L, 26L, 30L, 52L, 53L, 55L, 56L, 63L)

    @Test
    fun capturedRepliesLoseOnlyAdsAndPromotionModules() {
        for (name in listOf("ad-video.bin", "plain-1.bin", "plain-2.bin")) {
            val before = fixture(viewFixtures, name)
            val after = view(before)
            assertFalse(name, ProtoMessage.parse(after).has(Viewunite.ViewReply.CM))
            assertSame(name, after, view(after))
            assertSameBytes(introductionModules(before).filter { it.varint(Viewunite.Module.TYPE) !in promotionTypes }, introductionModules(after))
            val kept = ProtoMessage.parse(before)
            val result = ProtoMessage.parse(after)
            for (field in listOf(1, 2, 3, 4, 6, 10)) {
                assertEquals("$name field $field", kept.has(field), result.has(field))
            }
            for (field in listOf(1, 2, 3, 4, 6)) {
                assertArrayEquals("$name field $field", kept.message(field)!!.toByteArray(), result.message(field)!!.toByteArray())
            }
        }
    }

    @Test
    fun onlyIntroductionTabsAreWalked() {
        val promo = module(55L) { string(99, "goods") }
        val reply = viewReply(
            tabModule(2L, promo),
            tabModule(1L, promo, module(9L)),
            tabModule(3L, promo),
            tabModule(1L, module(63L), module(5L)),
            proto { message(Viewunite.TabModule.INTRODUCTION) { message(Viewunite.IntroductionTab.MODULES, promo) } },
        )

        val tabs = ProtoMessage.parse(view(reply)).message(Viewunite.ViewReply.TAB)!!.messages(Viewunite.Tab.TAB_MODULE)

        val remaining = tabs.map { tab -> tab.message(Viewunite.TabModule.INTRODUCTION)!!.messages(Viewunite.IntroductionTab.MODULES).map { it.varint(1) } }
        assertEquals(listOf(listOf(55L), listOf(9L), listOf(55L), listOf(5L), listOf(55L)), remaining)
    }

    private class Popup
    private class Task
    private class Activity(val popup: Popup?, val task: Task?)
    private class Success(val data: Any?)

    private fun clear(body: Any) = clearOgvPromotion(body, Activity::class.java.name, setOf(Popup::class.java.name))

    @Test
    fun animeActivityLosesPromotionsAndKeepsTheRest() {
        val activity = Activity(Popup(), Task())
        val body = Success(activity)

        val (result, blocked) = Blocked.tally { clear(body) }

        assertSame(body, result)
        assertEquals(null, activity.popup)
        assertEquals(true, activity.task != null)
        assertEquals(1L, blocked)
        assertEquals(0L, Blocked.tally { clear(body) }.second)
    }

    @Test
    fun emptyCmSlotsAreRemovedWithoutBeingCountedAsBlocked() {
        val (plain1, plain1Blocked) = Blocked.tally { view(fixture(viewFixtures, "plain-1.bin")) }
        val (plain2, plain2Blocked) = Blocked.tally { view(fixture(viewFixtures, "plain-2.bin")) }
        val (adVideo, adVideoBlocked) = Blocked.tally { view(fixture(viewFixtures, "ad-video.bin")) }

        assertFalse(ProtoMessage.parse(plain1).has(Viewunite.ViewReply.CM))
        assertFalse(ProtoMessage.parse(plain2).has(Viewunite.ViewReply.CM))
        assertFalse(ProtoMessage.parse(adVideo).has(Viewunite.ViewReply.CM))
        val plain1Promos = introductionModules(fixture(viewFixtures, "plain-1.bin")).count { it.varint(Viewunite.Module.TYPE) in promotionTypes }.toLong()
        val plain2Promos = introductionModules(fixture(viewFixtures, "plain-2.bin")).count { it.varint(Viewunite.Module.TYPE) in promotionTypes }.toLong()
        val adVideoPromos = introductionModules(fixture(viewFixtures, "ad-video.bin")).count { it.varint(Viewunite.Module.TYPE) in promotionTypes }.toLong()
        assertEquals(plain1Promos + 1L, plain1Blocked)
        assertEquals(plain2Promos, plain2Blocked)
        assertEquals(adVideoPromos, adVideoBlocked)

        val asyncEdit = edit(viewAd, "AIRelateAsync")
        val emptyAsyncCm = proto {
            message(Viewunite.AIRelateAsyncReply.CM) {
                message(2) { string(1, "type.googleapis.com/bilibili.ad.v1.AdsControlDto") }
                message(Viewunite.CM.SOURCE_CONTENT_ITEM) {
                    message(Viewunite.SourceContentItem.SOURCE_CONTENT) {
                        string(1, "type.googleapis.com/bilibili.ad.v1.SourceContentDto")
                        message(Viewunite.ProtoAny.VALUE) { string(1, "req-id"); varint(4, 1L) }
                    }
                }
            }
        }
        val (asyncAfter, asyncBlocked) = Blocked.tally { asyncEdit(emptyAsyncCm) }
        assertFalse(ProtoMessage.parse(asyncAfter).has(Viewunite.AIRelateAsyncReply.CM))
        assertEquals(0L, asyncBlocked)
    }

    @Test
    fun aResponseWithoutAnActivityIsLeftAlone() {
        for (body in listOf(Success(null), Success(Popup()))) assertSame(body, clear(body))
    }

    @Test
    fun newAnimePageActivityLosesPromotionsAndCountsOnlyPresentOnes() {
        val rule = viewAd.rules.filterIsInstance<Rule.Kx>()
            .single { it.serialName == "com.bilibili.ship.theseus2.ogv.activity.OgvActivityVo" }
        val data = JSONObject(
            """
            {
              "activity_id": 42,
              "container": [{"id": 1}],
              "watch_count_down_cfg": {"seconds": 30},
              "independent_win": {"win_id": "a"},
              "pp_float_layer": null,
              "play_half_container": {"url": "https://example.com"},
              "float_ball": {"icon": "ball"}
            }
            """.trimIndent(),
        )

        val (_, blocked) = Blocked.tally { rule.edit(data) }

        assertEquals(3L, blocked)
        assertFalse(data.has("independent_win"))
        assertTrue(data.isNull("pp_float_layer"))
        assertFalse(data.has("play_half_container"))
        assertFalse(data.has("float_ball"))
        assertEquals(42, data.getInt("activity_id"))
        assertTrue(data.has("container"))
        assertTrue(data.has("watch_count_down_cfg"))
        assertEquals(0L, Blocked.tally { rule.edit(data) }.second)
    }
}
