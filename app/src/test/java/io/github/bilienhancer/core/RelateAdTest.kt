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
private const val MINI_PROGRAM = 12L

class RelateAdTest : ViewuniteTest() {
    private val view = edit(relateAd, "View")
    private val feed = edit(relateAd, "RelatesFeed")
    private val endPage = edit(relateAd, "ViewEndPage")
    private val async = edit(relateAd, "AIRelateAsync")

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
    fun onlyTheRelatesFieldChangesAndConfigAndTabStay() {
        for (name in listOf("ad-video.bin", "plain-1.bin", "plain-2.bin")) {
            val before = fixture(viewFixtures, name)
            val after = view(before)
            assertEquals(name, ProtoMessage.parse(before).has(Viewunite.ViewReply.CM), ProtoMessage.parse(after).has(Viewunite.ViewReply.CM))
            assertEquals(name, moduleTypes(before), moduleTypes(after))
            val others = introductionModules(before).filter { it.varint(Viewunite.Module.TYPE) != relatedRecommend }
            assertSameBytes(others, introductionModules(after).filter { it.varint(Viewunite.Module.TYPE) != relatedRecommend })
            val relatesBefore = moduleOf(before, relatedRecommend).message(Viewunite.Module.RELATES)!!
            val relatesAfter = moduleOf(after, relatedRecommend).message(Viewunite.Module.RELATES)!!
            assertEquals(name, relatesBefore.has(2), relatesAfter.has(2))
            assertArrayEquals(name, relatesBefore.message(2)!!.toByteArray(), relatesAfter.message(2)!!.toByteArray())
        }
    }

    @Test
    fun theLoadMorePagesLoseTheirAdCardsAndKeepTheirPagination() {
        for (name in listOf("ad-video-1.bin", "ad-video-2.bin")) {
            val before = fixture(feedFixtures, name)
            val cards = feedCards(before)
            assertEquals(name, listOf(CM, CM), cards.map(::typeOf).filter { it in adTypes })

            val after = feed(before)

            assertSame(name, after, feed(after))
            assertSameBytes(cards.filter { typeOf(it) !in adTypes }, feedCards(after))
            assertArrayEquals(name, ProtoMessage.parse(before).message(2)!!.toByteArray(), ProtoMessage.parse(after).message(2)!!.toByteArray())
        }
    }

    @Test
    fun theCardPredicateDropsGameCmLiveAndMiniProgramAndNothingElse() {
        val cards = (0L..14L).map { relateCard(it, 100 + it) } + proto { message(Viewunite.RelateCard.BASIC_INFO) { varint(12, 200) } }

        val after = feed(proto { cards.forEach { message(Viewunite.RelatesFeedReply.RELATES, it) } })

        val kept = feedCards(after).map(::label)
        assertEquals(
            listOf("0:100", "1:101", "2:102", "3:103", "7:107", "8:108", "9:109", "10:110", "11:111", "13:113", "14:114", "null:200"),
            kept,
        )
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
    fun cmStockIsClearedOnEveryKeptCardAndNothingElseOfTheCardChanges() {
        val reply = feed(proto {
            message(Viewunite.RelatesFeedReply.RELATES, relateCard(AV, 1, cmStock = true))
            message(Viewunite.RelatesFeedReply.RELATES, relateCard(GAME, 2, cmStock = true))
            message(Viewunite.RelatesFeedReply.RELATES, relateCard(2L, 3, cmStock = true))
        })

        val cards = feedCards(reply)

        assertEquals(2, cards.size)
        assertArrayEquals(relateCard(AV, 1), cards[0].toByteArray())
        assertArrayEquals(relateCard(2L, 3), cards[1].toByteArray())
    }

    @Test
    fun relatesAreFilteredInEveryIntroductionModuleThatCarriesThemAndOnlyThere() {
        val ad = relateCard(CM, 9)
        val reply = viewReply(
            tabModule(
                Viewunite.TabType.TAB_INTRODUCTION,
                relatesModule(relateCard(AV, 1), ad),
                module(15L) { message(Viewunite.Module.RELATES) { message(Viewunite.Relates.CARDS, ad); message(Viewunite.Relates.CARDS, relateCard(2L, 2)) } },
                module(9L),
            ),
            tabModule(3L, relatesModule(ad)),
        )

        val after = view(reply)

        val modules = introductionModules(after)
        assertEquals(listOf("1:1"), labels(relatesIn(modules[0])))
        assertEquals(listOf("2:2"), labels(relatesIn(modules[1])))
        assertFalse(modules[2].has(Viewunite.Module.RELATES))
        val ogv = ProtoMessage.parse(after).message(Viewunite.ViewReply.TAB)!!.messages(Viewunite.Tab.TAB_MODULE)[1]
        assertEquals(listOf("5:9"), labels(ogv.message(Viewunite.TabModule.INTRODUCTION)!!.messages(Viewunite.IntroductionTab.MODULES).flatMap(::relatesIn)))
    }

    @Test
    fun theEndPageLosesItsAdCardsAndItsHalfScreenAd() {
        val half = proto {
            varint(1, 1)
            message(2) { string(1, "type.googleapis.com/bilibili.ad.v1.PauseSourceContentList") }
        }
        fun entry(index: Long, relate: ByteArray?) = proto {
            relate?.let { message(Viewunite.ViewEndPageCard.RELATE, it) }
            varint(2, index)
        }
        val reply = proto {
            message(Viewunite.ViewEndPageReply.RELATES, entry(1, relateCard(AV, 10, from = "operation")))
            message(Viewunite.ViewEndPageReply.RELATES, entry(2, relateCard(GAME, 11)))
            message(Viewunite.ViewEndPageReply.RELATES, entry(3, relateCard(AV, 12, cmStock = true)))
            message(Viewunite.ViewEndPageReply.RELATES, entry(4, relateCard(CM, 13)))
            message(Viewunite.ViewEndPageReply.RELATES, entry(5, relateCard(LIVE, 14)))
            message(Viewunite.ViewEndPageReply.RELATES, entry(6, relateCard(MINI_PROGRAM, 15)))
            message(Viewunite.ViewEndPageReply.RELATES, entry(7, relateCard(2L, 16)))
            message(Viewunite.ViewEndPageReply.RELATES, entry(8, null))
            message(Viewunite.ViewEndPageReply.HALF, half)
            varint(3, 2)
        }

        val result = ProtoMessage.parse(endPage(reply))

        val entries = result.messages(Viewunite.ViewEndPageReply.RELATES)
        assertEquals(listOf(3L, 7L, 8L), entries.map { it.varint(2) })
        assertArrayEquals(relateCard(AV, 12), entries[0].message(Viewunite.ViewEndPageCard.RELATE)!!.toByteArray())
        assertArrayEquals(relateCard(2L, 16), entries[1].message(Viewunite.ViewEndPageCard.RELATE)!!.toByteArray())
        assertFalse(entries[2].has(Viewunite.ViewEndPageCard.RELATE))
        assertFalse(result.has(Viewunite.ViewEndPageReply.HALF))
        assertEquals(2L, result.varint(3))
    }

    @Test
    fun theAsyncRelateReplyLosesItsCmAndItsAdCardsAndKeepsTheOtherModules() {
        val goods = module(55L) { string(99, "goods") }
        val reply = proto {
            message(Viewunite.AIRelateAsyncReply.CM) { message(2) { string(1, "ads_control") } }
            message(Viewunite.AIRelateAsyncReply.MODULE) {
                message(Viewunite.AsyncModule.MODULES, goods)
                message(Viewunite.AsyncModule.MODULES, relatesModule(relateCard(AV, 1, cmStock = true), relateCard(CM, 2), relateCard(LIVE, 3), relateCard(AV, 4)))
            }
            message(3) { string(1, "type.googleapis.com/x") }
        }

        val result = ProtoMessage.parse(async(reply))

        assertFalse(result.has(Viewunite.AIRelateAsyncReply.CM))
        assertTrue(result.has(3))
        val modules = result.message(Viewunite.AIRelateAsyncReply.MODULE)!!.messages(Viewunite.AsyncModule.MODULES)
        assertArrayEquals(goods, modules[0].toByteArray())
        assertArrayEquals(relatesModule(relateCard(AV, 1), relateCard(AV, 4)), modules[1].toByteArray())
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
}
