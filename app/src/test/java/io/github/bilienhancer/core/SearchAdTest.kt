package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertSame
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

    private fun item(card: Int, param: String) = proto {
        string(PARAM, param)
        message(card) { string(1, "card") }
        message(USER_ACT) { varint(1, 1) }
    }

    @Test
    fun everyPromotedCardAppendedToARealPageIsTheOnlyThingRemoved() {
        for (name in listOf("iphone", "taobao")) {
            val real = listFixture(SEARCH_ALL, name)
            val withAds = real + proto { PROMOTED.forEach { (kind, card) -> message(ALL_ITEM, item(card, kind)) } }
            assertSame(name, real, edit(SEARCH_ALL, real))
            assertArrayEquals(name, real, edit(SEARCH_ALL, withAds))
        }
    }

    @Test
    fun eachSearchRouteRemovesPromotionsOnlyFromItsOwnListAndPreservesOrganicCardsInOrder() {
        val promoted = PROMOTED.map { (kind, card) -> item(card, kind) }
        val organic = ORGANIC.map { (kind, card) -> item(card, kind) }
        val mixed = promoted + organic + promoted
        fun page(all: List<ByteArray>, byType: List<ByteArray>) = proto {
            string(1, "trackid")
            all.forEach { message(ALL_ITEM, it) }
            byType.forEach { message(BY_TYPE_ITEMS, it) }
            varint(14, 1)
        }

        val input = page(mixed, mixed)
        assertArrayEquals(SEARCH_ALL, page(organic, mixed), edit(SEARCH_ALL, input))
        assertArrayEquals(SEARCH_BY_TYPE, page(mixed, organic), edit(SEARCH_BY_TYPE, input))
    }
}
