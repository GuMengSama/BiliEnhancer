package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val AV = 1L
private const val CM = 5L
private const val GAME = 4L
private const val LIVE = 6L
private const val SPECIAL = 10L
private const val COURSE = 11L
private const val MINI_PROGRAM = 12L

class RelateAdTest : ViewuniteTest() {
    private val view = edit(relateAd, "View")
    private val feed = edit(relateAd, "RelatesFeed")

    private val adTypes = setOf(GAME, CM, LIVE, MINI_PROGRAM)

    private fun cardsOf(reply: ByteArray, type: Long = relatedRecommend) = relatesIn(moduleOf(reply, type))

    private fun feedCards(reply: ByteArray) = ProtoMessage.parse(reply).messages(Viewunite.RelatesFeedReply.RELATES)

    private fun typeOf(card: ProtoMessage) = card.varint(Viewunite.RelateCard.RELATE_CARD_TYPE)

    @Test
    fun capturedPagesLoseAdAndLiveCardsButKeepOtherCardsInOrder() {
        val expected = mapOf("ad-video.bin" to 3, "plain-1.bin" to 3, "plain-2.bin" to 1)
        for ((name, removed) in expected) {
            val input = fixture(viewFixtures, name)
            val edited = view(input)
            val before = cardsOf(input)
            val after = cardsOf(edited)
            assertSame(name, edited, view(edited))
            assertEquals(name, removed, before.size - after.size)
            assertSameBytes(before.filter { typeOf(it) !in adTypes }, after)
        }
    }

    @Test
    fun anAvCardIsDroppedOnlyWhenItsFromIsOperation() {
        val cards = listOf(
            relateCard(AV, 1, from = "operation"),
            relateCard(AV, 2, from = "recommend"),
            relateCard(AV, 3, from = ""),
            relateCard(AV, 4),
            relateCard(AV, 5, from = "Operation"),
            relateCard(2L, 6, from = "operation"),
            proto { varint(Viewunite.RelateCard.RELATE_CARD_TYPE, AV) },
        )

        val after = feed(proto { cards.forEach { message(Viewunite.RelatesFeedReply.RELATES, it) } })

        assertEquals(listOf("1:2", "1:3", "1:4", "1:5", "2:6", "1:null"), labels(feedCards(after)))
    }

    @Test
    fun courseCardsAreDroppedAndSpecialCardsOnlyWhenFromIsOperation() {
        val cards = listOf(
            relateCard(COURSE, 1),
            relateCard(COURSE, 2, from = "recommend"),
            relateCard(SPECIAL, 3, from = "operation"),
            relateCard(SPECIAL, 4, from = "recommend"),
            relateCard(SPECIAL, 5),
            relateCard(AV, 6),
        )

        val after = feed(proto { cards.forEach { message(Viewunite.RelatesFeedReply.RELATES, it) } })

        assertEquals(listOf("10:4", "10:5", "1:6"), labels(feedCards(after)))
    }

    @Test
    fun aResourceCardIsDroppedOnlyWhenItSellsShopGoods() {
        fun resource(mall: Boolean) = proto {
            varint(Viewunite.RelateCard.RELATE_CARD_TYPE, 3L)
            message(Viewunite.RelateCard.RESOURCE) { if (mall) message(Viewunite.RelateBangumiResourceCard.MALL_INFO) { string(1, "goods") } }
        }

        val after = feed(proto { listOf(resource(true), resource(false)).forEach { message(Viewunite.RelatesFeedReply.RELATES, it) } })

        assertSameBytes(listOf(ProtoMessage.parse(resource(false))), feedCards(after))
    }

    @Test
    fun viewAdAndRelateAdEachWorkAloneAndTogetherInEitherOrder() {
        val before = fixture(viewFixtures, "ad-video.bin")
        val viewAdOnly = edit(viewAd, "View")(before)
        val relateAdOnly = view(before)

        assertEquals(13, cardsOf(viewAdOnly).size)
        assertFalse(ProtoMessage.parse(viewAdOnly).has(Viewunite.ViewReply.CM))
        assertTrue(ProtoMessage.parse(relateAdOnly).has(Viewunite.ViewReply.CM))
        assertTrue(63L in moduleTypes(relateAdOnly))

        val viewThenRelate = view(viewAdOnly)
        val relateThenView = edit(viewAd, "View")(relateAdOnly)
        assertArrayEquals(viewThenRelate, relateThenView)
        assertEquals(10, cardsOf(viewThenRelate).size)
        assertFalse(63L in moduleTypes(viewThenRelate))
    }

    @Test
    fun theAsyncReplysUnderPlayerAdIsLeftToViewAd() {
        val cm = proto { string(1, "ad") }
        fun async(cm: ByteArray?, vararg modules: ByteArray) = proto {
            cm?.let { message(Viewunite.AIRelateAsyncReply.CM, it) }
            message(Viewunite.AIRelateAsyncReply.MODULE) { modules.forEach { message(Viewunite.AsyncModule.MODULES, it) } }
        }
        fun relates(vararg cards: ByteArray) = module(relatedRecommend) {
            message(Viewunite.Module.RELATES) { cards.forEach { message(Viewunite.Relates.CARDS, it) } }
        }
        val goods = module(Viewunite.ModuleType.MERCHANDISE)
        val ad = relateCard(CM, 1)
        val video = relateCard(AV, 2)
        val before = async(cm, goods, relates(ad, video))
        val viewAdEdit = edit(viewAd, "AIRelateAsync")
        val relateAdEdit = edit(relateAd, "AIRelateAsync")

        val (viewAdOnly, viewAdCount) = Blocked.tally { viewAdEdit(before) }
        val (relateAdOnly, relateAdCount) = Blocked.tally { relateAdEdit(before) }

        assertArrayEquals(async(null, relates(ad, video)), viewAdOnly)
        assertEquals(2L, viewAdCount)
        assertArrayEquals(async(cm, goods, relates(video)), relateAdOnly)
        assertEquals(1L, relateAdCount)
        assertArrayEquals(async(null, relates(video)), relateAdEdit(viewAdOnly))
        assertArrayEquals(async(null, relates(video)), viewAdEdit(relateAdOnly))
    }

    @Test
    fun emptyCmStockOnKeptCardIsRemovedWithoutBeingCounted() {
        fun cardWithCmStock(hasAdContent: Boolean) = proto {
            varint(Viewunite.RelateCard.RELATE_CARD_TYPE, AV)
            message(Viewunite.RelateCard.CM_STOCK) {
                string(1, "type.googleapis.com/bilibili.ad.v1.SourceContentDto")
                message(Viewunite.ProtoAny.VALUE) {
                    string(1, "req")
                    if (hasAdContent) message(Viewunite.SourceContentDto.AD_CONTENT) { varint(1, 99L) }
                }
            }
        }
        val emptyOnly = proto { message(Viewunite.RelatesFeedReply.RELATES, cardWithCmStock(false)) }
        val withAd = proto { message(Viewunite.RelatesFeedReply.RELATES, cardWithCmStock(true)) }

        val (emptyAfter, emptyCount) = Blocked.tally { feed(emptyOnly) }
        val (adAfter, adCount) = Blocked.tally { feed(withAd) }

        assertFalse(feedCards(emptyAfter).single().has(Viewunite.RelateCard.CM_STOCK))
        assertEquals(0L, emptyCount)
        assertFalse(feedCards(adAfter).single().has(Viewunite.RelateCard.CM_STOCK))
        assertEquals(1L, adCount)
    }
}
