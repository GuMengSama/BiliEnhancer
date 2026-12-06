package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val VIDEO_MENTIONS_FIELD = 53
private const val SPECIAL_TAG_FIELD = 28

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

    private fun mentionedGames(module: ProtoMessage): List<String> =
        module.message(VIDEO_MENTIONS_FIELD)!!.messages(1).flatMap { mention -> mention.messages(2).mapNotNull { it.message(2)?.string(1) } }

    private fun chips(module: ProtoMessage): List<Pair<String?, String?>> =
        module.message(SPECIAL_TAG_FIELD)!!.messages(1).map { it.string(3) to it.string(7) }

    @Test
    fun isOffByDefaultInTheAdCategoryAndRoutesTheViewAndTheAsyncRelateReply() {
        assertSame(viewAd, Features.byKey(Features.VIEW_AD))
        assertEquals(Category.PLAYER, viewAd.category)
        assertFalse(viewAd.defaultOn)
        assertEquals(listOf(route("View"), route("AIRelateAsync")), viewAd.rules.map { it.route })
    }

    @Test
    fun theAdVideoLosesItsAdSlotsAndItsGameDownloadCard() {
        val before = fixture(viewFixtures, "ad-video.bin")
        assertTrue(ProtoMessage.parse(before).has(Viewunite.ViewReply.CM))
        assertEquals(listOf(9L, 35L, 3L, 4L, 5L, 57L, 22L, 37L, 63L, 28L), moduleTypes(before))
        val mentions = moduleOf(before, 63L)
        assertEquals(listOf("疯狂水世界"), mentionedGames(mentions))
        assertEquals("视频提及", mentions.message(VIDEO_MENTIONS_FIELD)!!.string(4))

        val after = view(before)

        assertFalse(ProtoMessage.parse(after).has(Viewunite.ViewReply.CM))
        assertEquals(listOf(9L, 35L, 3L, 4L, 5L, 57L, 22L, 37L, 28L), moduleTypes(after))
    }

    @Test
    fun theTagChipUnderTheActionRowIsATopicTagLikeAnyOtherAndStays() {
        val before = fixture(viewFixtures, "ad-video.bin")
        assertEquals(listOf("疯狂水世界" to "topic"), chips(moduleOf(before, 37L)))

        val after = view(before)

        assertEquals(listOf("疯狂水世界" to "topic"), chips(moduleOf(after, 37L)))
        assertArrayEquals(moduleOf(before, 37L).toByteArray(), moduleOf(after, 37L).toByteArray())
        val other = fixture(viewFixtures, "plain-1.bin")
        assertEquals(listOf("巴啦啦小魔仙之魔法海萤堡" to "ogv_tab", "鬼畜星探企划" to "topic"), chips(moduleOf(other, 37L)))
    }

    @Test
    fun aPlainVideoLosesItsUnderPlayerAdAndItsGameCardToo() {
        val before = fixture(viewFixtures, "plain-1.bin")
        val cm = ProtoMessage.parse(before).message(Viewunite.ViewReply.CM)!!
        assertTrue(cm.has(5))
        assertEquals(listOf("不完全燃烧"), mentionedGames(moduleOf(before, 63L)))

        val after = view(before)

        assertFalse(ProtoMessage.parse(after).has(Viewunite.ViewReply.CM))
        assertEquals(listOf(9L, 35L, 3L, 4L, 5L, 57L, 8L, 37L, 28L), moduleTypes(after))
    }

    @Test
    fun aVideoWithoutPromotionModulesOnlyLosesItsCm() {
        val before = fixture(viewFixtures, "plain-2.bin")
        assertTrue(ProtoMessage.parse(before).has(Viewunite.ViewReply.CM))
        assertTrue(moduleTypes(before).none { it in promotionTypes })

        val after = view(before)

        assertFalse(ProtoMessage.parse(after).has(Viewunite.ViewReply.CM))
        assertSameBytes(introductionModules(before), introductionModules(after))
    }

    @Test
    fun everythingTheRuleKeepsKeepsItsBytes() {
        for (name in listOf("ad-video.bin", "plain-1.bin", "plain-2.bin")) {
            val before = fixture(viewFixtures, name)
            val after = view(before)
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
    fun aReplyWithNothingLeftToRemoveComesBackAsTheSameArray() {
        for (name in listOf("ad-video.bin", "plain-1.bin", "plain-2.bin")) {
            val once = view(fixture(viewFixtures, name))
            assertSame(name, once, view(once))
        }
        val empty = ByteArray(0)
        assertSame(empty, view(empty))
        val bare = introductionReply(module(9L), module(37L))
        assertSame(bare, view(bare))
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
    fun aReplyWithoutATabOnlyLosesItsCm() {
        val arc = proto { string(5, "BV1771CzSEso") }
        val reply = proto {
            message(Viewunite.ViewReply.CM) { message(2) { string(1, "ads_control") } }
            message(2, arc)
        }

        val result = ProtoMessage.parse(view(reply))

        assertFalse(result.has(Viewunite.ViewReply.CM))
        assertArrayEquals(arc, result.message(2)!!.toByteArray())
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
    fun anAsyncRelateReplyWithoutPromotionsComesBackAsTheSameArray() {
        val clean = proto { message(Viewunite.AIRelateAsyncReply.MODULE) { message(Viewunite.AsyncModule.MODULES, relatesModule(relateCard(1L, 11L))) } }
        assertSame(clean, async(clean))
        val noModule = proto { message(Viewunite.AIRelateAsyncReply.CM) { string(1, "x") } }
        assertSame(noModule, async(noModule))
    }

    private fun router(enabled: Boolean): Pair<Router, RecordingLogger> {
        val log = RecordingLogger()
        val config = Config(listOf(viewAd))
        config.reload(flags(Features.VIEW_AD to enabled))
        return Router(listOf(viewAd), config, log) to log
    }

    private fun status(router: Router) = router.featureStatuses(installedPoints()).first { it.key == Features.VIEW_AD }.status

    @Test
    fun theRouterEditsAnEnabledFeaturesReplyAndCountsTheHit() {
        val (router, _) = router(enabled = true)
        val before = fixture(viewFixtures, "ad-video.bin")
        assertTrue(router.mossWanted(route("View")))

        val after = router.applyMoss(route("View"), before)

        assertFalse(ProtoMessage.parse(after).has(Viewunite.ViewReply.CM))
        assertFalse(63L in moduleTypes(after))
        assertEquals(HookStatus.Active(1), status(router))
    }

    @Test
    fun theRouterLeavesTheReplyAloneWhenTheFeatureIsOff() {
        val (router, _) = router(enabled = false)
        val before = fixture(viewFixtures, "ad-video.bin")

        assertSame(before, router.applyMoss(route("View"), before))
        assertSame(before, router.applyMoss(route("AIRelateAsync"), before))
        assertEquals(HookStatus.Off, status(router))
    }

    @Test
    fun aReplyThatIsNotProtobufComesThroughAndFailsOnlyTheFeature() {
        val (router, _) = router(enabled = true)
        val garbage = byteArrayOf(0x0A, 0x7F, 0x01)

        assertSame(garbage, router.applyMoss(route("View"), garbage))
        assertTrue(status(router) is HookStatus.Failed)
        val plain = fixture(viewFixtures, "plain-2.bin")
        assertSame(plain, router.applyMoss(route("View"), plain))
    }
}
