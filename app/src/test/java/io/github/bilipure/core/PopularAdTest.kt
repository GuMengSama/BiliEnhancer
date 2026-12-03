package io.github.bilipure.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RPC = "bilibili.app.show.v1.Popular/Index"
private const val ITEMS = 1
private const val SMALL_COVER_V5 = 1
private const val POPULAR_TOP_ENTRANCE = 9
private const val SMALL_COVER_V5_AD = 11
private const val BASE = 1
private const val PARAM = 4
private const val AD_INFO = 12
private const val IS_AD = 9
private const val IS_AD_LOC = 12
private const val NATURE_AD = 17

class PopularAdTest {
    private fun edit(bytes: ByteArray) = popularAd.mossEdit(RPC, bytes)

    private fun page(number: Int) = listFixture(RPC, number.toString())

    private fun cards(bytes: ByteArray) = ProtoMessage.parse(bytes).messages(ITEMS)

    private fun params(bytes: ByteArray): List<String> = cards(bytes).map { card ->
        (1..12).firstNotNullOf { card.message(it) }.message(BASE)!!.string(PARAM).orEmpty()
    }

    /** A card holding oneof [item], whose base has [param] and, when given, an ad_info built by [adInfo]. */
    private fun card(item: Int, param: String, adInfo: (ProtoWriter.() -> Unit)? = null) = proto {
        message(item) {
            message(BASE) {
                string(PARAM, param)
                if (adInfo != null) message(AD_INFO, adInfo)
            }
        }
    }

    private fun reply(vararg cards: ByteArray) = proto {
        cards.forEach { message(ITEMS, it) }
        string(3, "ver")
    }

    private fun survivors(vararg cards: ByteArray) = params(edit(reply(*cards)))

    @Test
    fun theRealPagesHoldNoAdCardAndComeBackAsTheSameArray() {
        for ((number, count) in listOf(1 to 11, 2 to 10)) {
            val bytes = page(number)
            assertEquals(count, cards(bytes).size)
            assertTrue(cards(bytes).none { it.has(SMALL_COVER_V5_AD) })
            assertSame(bytes, edit(bytes))
        }
    }

    @Test
    fun anAdCardAppendedToARealPageIsTheOnlyThingRemoved() {
        for (number in 1..2) {
            val real = page(number)
            val withAd = real + proto { message(ITEMS, card(SMALL_COVER_V5_AD, "the-ad")) }
            assertTrue("the-ad" in params(withAd))
            val out = edit(withAd)
            assertFalse("the-ad" in params(out))
            assertArrayEquals(real, out)
        }
    }

    @Test
    fun aSmallCoverV5AdCardGoesWhetherOrNotItCarriesAdInfo() {
        assertEquals(listOf("organic"), survivors(card(SMALL_COVER_V5_AD, "bare"), card(SMALL_COVER_V5, "organic"), card(SMALL_COVER_V5_AD, "info") { varint(IS_AD, 1) }))
    }

    @Test
    fun aCardOfAnyOneofItemWhoseAdInfoIsAdGoes() {
        for (item in 1..12) {
            val kept = card(POPULAR_TOP_ENTRANCE, "kept")
            assertEquals("item $item", listOf("kept"), survivors(card(item, "flagged") { varint(IS_AD, 1) }, kept))
        }
    }

    @Test
    fun aNatureAdCardGoesEvenWithoutTheIsAdFlag() {
        assertEquals(listOf("kept"), survivors(card(SMALL_COVER_V5, "nature") { varint(NATURE_AD, 1) }, card(SMALL_COVER_V5, "kept")))
    }

    @Test
    fun anAdSlotFilledWithOrganicContentStays() {
        val slot = card(SMALL_COVER_V5, "slot") {
            varint(IS_AD, 0)
            varint(IS_AD_LOC, 1)
            varint(NATURE_AD, 0)
        }
        assertEquals(listOf("slot", "plain"), survivors(slot, card(SMALL_COVER_V5, "plain")))
    }

    @Test
    fun theFlagsCountOnlyOnTheBaseOfTheCard() {
        val misplaced = proto {
            message(SMALL_COVER_V5) {
                message(BASE) { string(PARAM, "misplaced") }
                message(AD_INFO) { varint(IS_AD, 1) }
            }
        }
        assertEquals(listOf("misplaced"), survivors(misplaced))
    }

    @Test
    fun theOtherFieldsOfThePageSurvive() {
        val out = edit(reply(card(SMALL_COVER_V5_AD, "ad"), card(SMALL_COVER_V5, "kept")))
        assertEquals("ver", ProtoMessage.parse(out).string(3))
        assertEquals(listOf("kept"), params(out))
    }

    @Test
    fun aPageWithoutItemsComesBackAsTheSameArray() {
        val bytes = proto { string(3, "ver") }
        assertSame(bytes, edit(bytes))
    }

    @Test
    fun theEnabledFeatureEditsThePageAndCountsAHitTheDisabledOneLeavesItAlone() {
        val withAd = page(1) + proto { message(ITEMS, card(SMALL_COVER_V5_AD, "the-ad")) }
        val on = routerFor(popularAd, enabled = true)
        assertArrayEquals(page(1), on.applyMoss(RPC, withAd))
        assertEquals(HookStatus.Active(1), on.statusOf(popularAd))
        val off = routerFor(popularAd, enabled = false)
        assertSame(withAd, off.applyMoss(RPC, withAd))
        assertEquals(HookStatus.Off, off.statusOf(popularAd))
    }

    @Test
    fun theFeatureIsAnAdFeatureOnByDefault() {
        assertSame(popularAd, Features.byKey(Features.POPULAR_AD))
        assertEquals(Category.AD, popularAd.category)
        assertTrue(popularAd.defaultOn)
        assertEquals(listOf(RPC), popularAd.rules.map { it.route })
    }
}
