package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SEARCH_ALL = "bilibili.polymer.app.search.v1.Search/SearchAll"
private const val SEARCH_BY_TYPE = "bilibili.polymer.app.search.v1.Search/SearchByType"
private const val ALL_ITEM = 4
private const val BY_TYPE_ITEMS = 6
private const val PARAM = 2
private const val USER_ACT = 63

private val PROMOTED = mapOf("cm" to 25, "purchase" to 12, "game" to 11, "top_game" to 29, "related_game_card" to 84, "cheese" to 51)
private val ORGANIC = mapOf("special" to 7, "article" to 8, "banner" to 9, "live" to 10, "ogv_card" to 19, "av" to 37, "bangumi" to 38, "related_search" to 52, "live_inline" to 28)

class SearchAdTest {
    private fun edit(rpc: String, bytes: ByteArray) = searchAd.mossEdit(rpc, bytes)

    private fun items(bytes: ByteArray, field: Int) = ProtoMessage.parse(bytes).messages(field)

    private fun params(bytes: ByteArray, field: Int): List<String> = items(bytes, field).map { it.string(PARAM)!! }

    private fun item(card: Int, param: String) = proto {
        string(PARAM, param)
        message(card) { string(1, "card") }
        message(USER_ACT) { varint(1, 1) }
    }

    private fun searchAll(vararg items: ByteArray) = proto {
        string(1, "keyword")
        items.forEach { message(ALL_ITEM, it) }
        varint(14, 1)
    }

    private fun byType(vararg items: ByteArray) = proto {
        string(4, "keyword")
        items.forEach { message(BY_TYPE_ITEMS, it) }
        varint(10, 1)
    }

    @Test
    fun theRealResultPagesHoldNoPromotedCardAndComeBackAsTheSameArray() {
        for (name in listOf("iphone", "taobao")) {
            val bytes = listFixture(SEARCH_ALL, name)
            val cards = items(bytes, ALL_ITEM)
            assertEquals(name, 20, cards.size)
            assertTrue(name, cards.none { card -> PROMOTED.values.any(card::has) })
            assertSame(name, bytes, edit(SEARCH_ALL, bytes))
        }
    }

    @Test
    fun everyPromotedCardAppendedToARealPageIsTheOnlyThingRemoved() {
        for (name in listOf("iphone", "taobao")) {
            val real = listFixture(SEARCH_ALL, name)
            val withAds = real + proto { PROMOTED.forEach { (kind, card) -> message(ALL_ITEM, item(card, kind)) } }
            assertEquals(20 + PROMOTED.size, items(withAds, ALL_ITEM).size)
            assertArrayEquals(name, real, edit(SEARCH_ALL, withAds))
        }
    }

    @Test
    fun eachPromotedKindGoesFromBothReplies() {
        for ((kind, card) in PROMOTED) {
            val kept = item(ORGANIC.getValue("av"), "kept")
            assertEquals(kind, listOf("kept"), params(edit(SEARCH_ALL, searchAll(item(card, kind), kept)), ALL_ITEM))
            assertEquals(kind, listOf("kept"), params(edit(SEARCH_BY_TYPE, byType(item(card, kind), kept)), BY_TYPE_ITEMS))
        }
    }

    @Test
    fun organicKindsStayInOrder() {
        val organic = ORGANIC.map { (kind, card) -> item(card, kind) }
        val mixed = organic.flatMap { listOf(item(PROMOTED.getValue("cm"), "ad"), it) }.toTypedArray()
        assertEquals(ORGANIC.keys.toList(), params(edit(SEARCH_ALL, searchAll(*mixed)), ALL_ITEM))
        assertEquals(ORGANIC.keys.toList(), params(edit(SEARCH_BY_TYPE, byType(*mixed)), BY_TYPE_ITEMS))
    }

    @Test
    fun anItemWithNoCardAtAllStays() {
        val bare = proto { string(PARAM, "bare") }
        assertEquals(listOf("bare"), params(edit(SEARCH_ALL, searchAll(bare)), ALL_ITEM))
    }

    @Test
    fun eachRuleEditsOnlyItsOwnItemListAndKeepsTheOtherFields() {
        val ad = item(PROMOTED.getValue("game"), "ad")
        val both = proto {
            message(ALL_ITEM, ad)
            message(BY_TYPE_ITEMS, ad)
            string(1, "trackid")
        }
        val all = edit(SEARCH_ALL, both)
        assertEquals(emptyList<String>(), params(all, ALL_ITEM))
        assertEquals(listOf("ad"), params(all, BY_TYPE_ITEMS))
        val byType = edit(SEARCH_BY_TYPE, both)
        assertEquals(listOf("ad"), params(byType, ALL_ITEM))
        assertEquals(emptyList<String>(), params(byType, BY_TYPE_ITEMS))
        assertEquals("trackid", ProtoMessage.parse(byType).string(1))
        val out = edit(SEARCH_ALL, searchAll(item(PROMOTED.getValue("cm"), "ad"), item(ORGANIC.getValue("av"), "kept")))
        assertEquals("keyword", ProtoMessage.parse(out).string(1))
        assertEquals(1L, ProtoMessage.parse(out).varint(14))
        assertEquals("keyword", ProtoMessage.parse(edit(SEARCH_BY_TYPE, byType(item(PROMOTED.getValue("cm"), "ad")))).string(4))
    }

    @Test
    fun aReplyWithoutItemsComesBackAsTheSameArray() {
        val bytes = searchAll()
        assertSame(bytes, edit(SEARCH_ALL, bytes))
        assertSame(bytes, edit(SEARCH_BY_TYPE, bytes))
    }

    @Test
    fun theEnabledFeatureEditsTheReplyAndCountsAHitPerRpcTheDisabledOneLeavesItAlone() {
        val real = listFixture(SEARCH_ALL, "iphone")
        val withAd = real + proto { message(ALL_ITEM, item(PROMOTED.getValue("cm"), "the-ad")) }
        val on = routerFor(searchAd, enabled = true)
        assertArrayEquals(real, on.applyMoss(SEARCH_ALL, withAd))
        assertEquals(HookStatus.Active(1), on.statusOf(searchAd))
        val typed = byType(item(PROMOTED.getValue("cheese"), "course"), item(ORGANIC.getValue("av"), "kept"))
        assertEquals(listOf("kept"), params(on.applyMoss(SEARCH_BY_TYPE, typed), BY_TYPE_ITEMS))
        assertEquals(HookStatus.Active(2), on.statusOf(searchAd))
        val off = routerFor(searchAd, enabled = false)
        assertSame(withAd, off.applyMoss(SEARCH_ALL, withAd))
        assertSame(typed, off.applyMoss(SEARCH_BY_TYPE, typed))
        assertEquals(HookStatus.Off, off.statusOf(searchAd))
    }

    @Test
    fun theFeatureIsAnAdFeatureOffByDefault() {
        assertSame(searchAd, Features.byKey(Features.SEARCH_AD))
        assertEquals(Category.SEARCH, searchAd.category)
        assertFalse(searchAd.defaultOn)
        assertEquals(listOf(SEARCH_ALL, SEARCH_BY_TYPE), searchAd.rules.map { it.route })
    }
}
