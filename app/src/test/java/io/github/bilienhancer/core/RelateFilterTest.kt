package io.github.bilienhancer.core

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class RelateFilterTest : ViewuniteTest() {
    private val config = Config(Features.all)
    private val captured = fixture(viewFixtures, "ad-video.bin")

    @After
    fun resetSettings() {
        config.reload(flags())
    }

    private fun select(types: String = "", keywords: String = "") =
        config.reload(flags(strings = mapOf("relate_filter_types" to types, "relate_filter_keywords" to keywords)))

    private fun card(type: Long, title: String? = null) = proto {
        varint(Viewunite.RelateCard.RELATE_CARD_TYPE, type)
        message(Viewunite.RelateCard.BASIC_INFO) { title?.let { string(Viewunite.CardBasicInfo.TITLE, it) } }
    }

    private fun feedOf(cards: List<ByteArray>) = proto { cards.forEach { message(Viewunite.RelatesFeedReply.RELATES, it) } }

    private fun feedCards(reply: ByteArray) = ProtoMessage.parse(reply).messages(Viewunite.RelatesFeedReply.RELATES)

    private fun typesOf(cards: List<ProtoMessage>) = cards.map { it.varint(Viewunite.RelateCard.RELATE_CARD_TYPE) }

    private fun titlesOf(cards: List<ProtoMessage>) =
        cards.map { it.message(Viewunite.RelateCard.BASIC_INFO)?.string(Viewunite.CardBasicInfo.TITLE) }

    /** A page the host would load another one after. */
    private fun pageOf(vararg cards: ByteArray) = feedOf(cards.toList()) + proto {
        message(Viewunite.RelatesFeedReply.PAGINATION) { string(Viewunite.Pagination.NEXT, "next") }
    }

    private fun startVideo() = edit(relateFilter, "View")(viewReply())

    private fun isStubbed(reply: ByteArray) = typesOf(feedCards(reply)) == listOf(0L)

    private fun capturedCards(reply: ByteArray) = relatesIn(moduleOf(reply, relatedRecommend))

    @Test
    fun eachOptionDropsItsOwnTypesAndNoOptionDropsAdsOrUnknownTypes() {
        val dropped = mapOf(
            "video" to listOf(1L), "bangumi" to listOf(2L, 8L, 9L), "resource" to listOf(3L),
            "game" to listOf(4L), "live" to listOf(6L), "ai" to listOf(7L), "special" to listOf(10L), "course" to listOf(11L),
            "mini_program" to listOf(12L), "history" to listOf(13L),
        )
        assertEquals(dropped.keys.toList(), (relateFilter.setting as MultiChoiceSetting).options.map { it.key })
        val reply = feedOf((0L..15L).map(::card) + proto { message(Viewunite.RelateCard.BASIC_INFO) {} })
        val filter = edit(relateFilter, "RelatesFeed")
        for ((key, types) in dropped) {
            select(types = key)
            val (after, count) = Blocked.tally { filter(reply) }
            assertEquals(key, (0L..15L) - types.toSet() + null, typesOf(feedCards(after)))
            assertEquals(key, types.size.toLong(), count)
        }
        select(types = dropped.keys.joinToString(","))
        assertEquals(listOf(0L, 5L, 14L, 15L, null), typesOf(feedCards(filter(reply))))
    }

    @Test
    fun aKeywordOrRegexDropsMatchingTitlesOfAnyTypeAndABrokenRegexIsSkipped() {
        val reply = feedOf(listOf(card(1, "iPhone 开箱"), card(6, "震惊了全体"), card(5), card(99, "IPHONE"), card(1, "/[/"), card(2, "别的")))
        select(keywords = "iphone\n/震惊.*体/\n/[/")
        val (after, count) = Blocked.tally { edit(relateKeyword, "RelatesFeed")(reply) }
        assertEquals(listOf(null, "/[/", "别的"), titlesOf(feedCards(after)))
        assertEquals(3L, count)
    }

    @Test
    fun aCapturedPageKeepsTheOtherCardsInOrder() {
        val before = capturedCards(captured)
        select(types = "live", keywords = "大肥鱼")

        val byType = capturedCards(edit(relateFilter, "View")(captured))
        assertSameBytes(before.filter { it.varint(Viewunite.RelateCard.RELATE_CARD_TYPE) != Viewunite.RelateCardType.LIVE }, byType)
        assertEquals(before.size - 1, byType.size)

        val byTitle = capturedCards(edit(relateKeyword, "View")(captured))
        assertSameBytes(before.filter { titlesOf(listOf(it)).single()?.contains("大肥鱼") != true }, byTitle)
        assertEquals(before.size - 3, byTitle.size)
    }

    @Test
    fun theEndPageAndTheAsyncReplyLoseCardsButKeepTheirAds() {
        val unwanted = card(Viewunite.RelateCardType.LIVE, "不想看")
        val wanted = card(Viewunite.RelateCardType.AV, "想看")
        fun endPage(vararg cards: ByteArray) = proto {
            cards.forEach { message(Viewunite.ViewEndPageReply.RELATES) { message(Viewunite.ViewEndPageCard.RELATE, it) } }
            message(Viewunite.ViewEndPageReply.HALF) { string(1, "ad") }
        }
        fun async(vararg cards: ByteArray) = proto {
            message(Viewunite.AIRelateAsyncReply.CM) { string(1, "ad") }
            message(Viewunite.AIRelateAsyncReply.MODULE) {
                message(Viewunite.AsyncModule.MODULES, module(relatedRecommend) {
                    message(Viewunite.Module.RELATES) { cards.forEach { message(Viewunite.Relates.CARDS, it) } }
                })
            }
        }
        select(types = "live", keywords = "不想看")
        for (feature in listOf(relateFilter, relateKeyword)) {
            assertArrayEquals(feature.key, endPage(wanted), edit(feature, "ViewEndPage")(endPage(unwanted, wanted)))
            assertArrayEquals(feature.key, async(wanted), edit(feature, "AIRelateAsync")(async(unwanted, wanted)))
        }
    }

    @Test
    fun aCapturedPageLeftEmptyKeepsItsPaginationAndGetsAStub() {
        startVideo()
        select(types = "video")
        val page = edit(relateAd, "RelatesFeed")(fixture("bilibili.app.viewunite.v1.View_RelatesFeed", "ad-video-2.bin"))
        val (after, count) = Blocked.tally { edit(relateFilter, "RelatesFeed")(page) }
        assertEquals(feedCards(page).size.toLong(), count)
        assertArrayEquals(byteArrayOf(0x08, 0, 0x62, 0), feedCards(after).single().toByteArray())
        val withoutCards = { reply: ByteArray -> ProtoMessage.edit(reply) { it.remove(Viewunite.RelatesFeedReply.RELATES) } }
        assertArrayEquals(withoutCards(page), withoutCards(after))
    }

    @Test
    fun onlyAPageTheFeatureEmptiedAndThatHasANextGetsAStub() {
        startVideo()
        select(types = "live", keywords = "不想看")
        val unwanted = card(Viewunite.RelateCardType.LIVE, "不想看")
        for (feature in listOf(relateFilter, relateKeyword)) {
            val feed = edit(feature, "RelatesFeed")
            assertEquals(feature.key, 0, feed(feedOf(listOf(unwanted))).size)
            val noNext = proto { message(Viewunite.RelatesFeedReply.PAGINATION) { varint(1, 20).string(Viewunite.Pagination.NEXT, "") } }
            assertArrayEquals(feature.key, noNext, feed(feedOf(listOf(unwanted)) + noNext))
            assertArrayEquals(feature.key, pageOf(), feed(pageOf()))
            assertEquals(feature.key, listOf(1L), typesOf(feedCards(feed(pageOf(unwanted, card(1))))))
        }
    }

    @Test
    fun aStubIsLeftAloneByTheOtherFeatureAndByRelateAd() {
        startVideo()
        select(types = "live", keywords = "不想看\n/.*/")
        val page = pageOf(card(Viewunite.RelateCardType.LIVE, "不想看"))
        for ((first, second) in listOf(relateFilter to relateKeyword, relateKeyword to relateFilter)) {
            val stubbed = edit(first, "RelatesFeed")(page)
            for (feature in listOf(second, relateAd)) assertSame(feature.key, stubbed, edit(feature, "RelatesFeed")(stubbed))
        }
    }

    @Test
    fun fivePagesInARowGetAStubOverBothFeaturesUntilAPageKeepsACardOrAnotherVideoStarts() {
        startVideo()
        select(types = "live", keywords = "不想看")
        val type = edit(relateFilter, "RelatesFeed")
        val title = edit(relateKeyword, "RelatesFeed")
        val unwanted = card(Viewunite.RelateCardType.LIVE, "不想看")
        fun stubbedOf(pages: Int) = (1..pages).count { isStubbed((if (it % 2 == 0) type else title)(pageOf(unwanted))) }

        assertEquals(5, stubbedOf(7))
        type(pageOf())
        type(feedOf(listOf(unwanted)))
        assertEquals("pages that change nothing", 0, stubbedOf(1))
        type(pageOf(unwanted, card(1)))
        assertEquals("a kept card", 5, stubbedOf(7))
        select(types = "live")
        edit(relateKeyword, "View")(captured)
        select(types = "live", keywords = "不想看")
        assertEquals("another video", 5, stubbedOf(7))
    }

    @Test
    fun aPageThatOneFeatureKeepsAndTheOtherEmptiesCountsAsEmptied() {
        startVideo()
        select(types = "live", keywords = "不想看")
        val type = edit(relateFilter, "RelatesFeed")
        val title = edit(relateKeyword, "RelatesFeed")
        val emptiedTogether = { title(type(pageOf(card(Viewunite.RelateCardType.LIVE), card(1, "不想看")))) }
        assertEquals(5, (1..7).count { isStubbed(emptiedTogether()) })
        title(type(pageOf(card(1, "想看"))))
        assertEquals(5, (1..7).count { isStubbed(emptiedTogether()) })
    }

    @Test
    fun aKeywordDropsQueuedVideosByTitleAndTheTypeFilterLeavesTheQueueAlone() {
        fun queued(title: String) = proto { varint(1, 7).string(3, title).string(7, "av").string(14, "不想看") }
        fun queue(vararg videos: ByteArray) = proto { videos.forEach { message(1, it) } }
        fun edit(feature: Feature) = feature.rules.filterIsInstance<Rule.Moss>().singleOrNull { it.rpc == "bilibili.app.view.v1.View/ContinuousPlay" }?.edit
        val kept = queued("想看")
        val untitled = proto { varint(1, 8) }
        val byTitle = edit(relateKeyword)!!

        select(types = "video", keywords = "不想看")
        val (after, count) = Blocked.tally { byTitle(queue(queued("不想看这个"), kept, untitled)) }
        assertArrayEquals(queue(kept, untitled), after)
        assertEquals(1L, count)
        assertEquals(0, byTitle(queue(queued("不想看"))).size)
        val unmatched = queue(kept)
        assertSame(unmatched, byTitle(unmatched))
        assertEquals(null, edit(relateFilter))
    }

    @Test
    fun nothingSelectedOrNothingMatchedReturnsTheReplyItself() {
        for ((types, keywords) in listOf("" to "", "" to "/[/", "course" to "没有这个标题")) {
            select(types, keywords)
            for (feature in listOf(relateFilter, relateKeyword)) assertSame("${feature.key} $types $keywords", captured, edit(feature, "View")(captured))
        }
    }

    @Test
    fun theFiltersAndRelateAdGiveTheSameReplyInAnyOrder() {
        select(types = "bangumi", keywords = "眼镜")
        val page = fixture(viewFixtures, "plain-2.bin")
        val edits = listOf(relateAd, relateFilter, relateKeyword).map { edit(it, "View") }
        val (ad, type, title) = edits
        val expected = title(type(ad(page)))
        for (order in listOf(listOf(ad, title, type), listOf(type, ad, title), listOf(type, title, ad), listOf(title, ad, type), listOf(title, type, ad))) {
            assertArrayEquals(expected, order.fold(page) { reply, edit -> edit(reply) })
        }
    }

    /** A page [relateAd] empties gets no stub, so a filter has to see what it left. */
    @Test
    fun relateAdRunsBeforeTheFilters() {
        val features = listOf(relateAd, relateFilter, relateKeyword)
        assertEquals(features, Features.all.filter { it in features })
    }
}
