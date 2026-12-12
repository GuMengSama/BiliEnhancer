package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test


class ViewAdTest : ViewuniteTest() {
    private val view = edit(viewAd, "View")
    private val async = edit(viewAd, "AIRelateAsync")

    private val promotion = listOf(
        "ACTIVITY" to 18L,
        "ACTIVITY_ENTRANCE" to 26L,
        "BANNER" to 30L,
        "ACTIVITY_STAR_RAIL" to 52L,
        "ACTIVITY_IFRAME" to 53L,
        "MERCHANDISE" to 55L,
        "ACTIVITY_GUIDANCE_BAR" to 56L,
        "VIDEO_MENTIONS" to 63L,
    )
    private val ordinary = listOf(
        "UGC_HEADLINE" to 3L,
        "UGC_INTRODUCTION" to 4L,
        "KING_POSITION" to 5L,
        "HONOR" to 8L,
        "OWNER" to 9L,
        "ACTIVITY_RESERVE" to 11L,
        "LIVE_ORDER" to 12L,
        "RELATE" to 15L,
        "UGC_SEASON" to 22L,
        "RELATED_RECOMMEND" to 28L,
        "ATTENTION_RECOMMEND" to 35L,
        "SPECIALTAG" to 37L,
        "UP_RESERVE_MANAGE_BAR" to 59L,
        "PUGV_ACTIVITY" to 60L,
        "AI_TIP" to 57L,
        "QUESTIONAIRE" to 58L,
        "SEARCH_QUERY" to 65L,
    )
    private val promotionTypes = promotion.map { it.second }.toSet()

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
    fun everyPromotionTypeGoesAndEveryOtherTypeStaysInOrder() {
        val promoted = promotion.map { (name, type) -> module(type) { string(99, name) } }
        val kept = ordinary.map { (name, type) -> module(type) { string(99, name) } }
        val untyped = proto { string(99, "untyped") }
        val mixed = promoted.zip(kept).flatMap { listOf(it.first, it.second) } + kept.drop(promoted.size) + untyped + promoted

        val after = view(introductionReply(*mixed.toTypedArray()))

        val expected = kept + untyped
        assertEquals(expected.size, introductionModules(after).size)
        introductionModules(after).zip(expected).forEach { (actual, wanted) -> assertArrayEquals(wanted, actual.toByteArray()) }
        assertEquals(ordinary.map<Pair<String, Long>, Long?> { it.second } + listOf<Long?>(null), moduleTypes(after))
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

    @Test
    fun theAsyncRelateReplyLosesGoodsAndVideoMentionsAndKeepsTheRelatesTheCmAndTheSupplement() {
        val relates = relatesModule(relateCard(1L, 11L), relateCard(5L, 12L))
        val reply = proto {
            message(Viewunite.AIRelateAsyncReply.CM) { message(2) { string(1, "ads_control") } }
            message(Viewunite.AIRelateAsyncReply.MODULE) {
                message(Viewunite.AsyncModule.MODULES, module(55L) { string(99, "goods") })
                message(Viewunite.AsyncModule.MODULES, module(63L) { string(99, "mentions") })
                message(Viewunite.AsyncModule.MODULES, relates)
            }
            message(3) { string(1, "type.googleapis.com/x") }
        }

        val result = ProtoMessage.parse(async(reply))

        val modules = result.message(Viewunite.AIRelateAsyncReply.MODULE)!!.messages(Viewunite.AsyncModule.MODULES)
        assertEquals(listOf(relatedRecommend), modules.map { it.varint(Viewunite.Module.TYPE) })
        assertArrayEquals(relates, modules.single().toByteArray())
        assertTrue(result.has(Viewunite.AIRelateAsyncReply.CM))
        assertTrue(result.has(3))
        val again = async(reply)
        assertSame(again, async(again))
    }

    @Test
    fun aReplyThatIsNotProtobufComesThroughAndFailsOnlyTheFeature() {
        val config = Config(listOf(viewAd)).also { it.reload(flags(Features.VIEW_AD to true)) }
        val router = Router(listOf(viewAd), config, RecordingLogger())
        val garbage = byteArrayOf(0x0A, 0x7F, 0x01)

        assertSame(garbage, router.applyMoss(route("View"), garbage))
        assertTrue(router.featureStatuses(installedPoints()).single().status is HookStatus.Failed)
        val plain = fixture(viewFixtures, "plain-2.bin")
        assertSame(plain, router.applyMoss(route("View"), plain))
    }
}
