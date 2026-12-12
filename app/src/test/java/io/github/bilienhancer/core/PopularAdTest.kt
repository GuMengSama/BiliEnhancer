package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertSame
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

    @Test
    fun anAdCardAppendedToARealPageIsTheOnlyThingRemoved() {
        for (number in 1..2) {
            val real = page(number)
            val withAd = real + proto { message(ITEMS, card(SMALL_COVER_V5_AD, "the-ad")) }
            assertSame(real, edit(real))
            val out = edit(withAd)
            assertArrayEquals(real, out)
        }
    }

    @Test
    fun adFlagsOnTheCardBaseRemoveAdsButNotOrganicSlots() {
        val organic = card(SMALL_COVER_V5, "slot") { varint(IS_AD_LOC, 1); varint(IS_AD, 0); varint(NATURE_AD, 0) }
        val kept = card(POPULAR_TOP_ENTRANCE, "kept")
        val misplaced = proto {
            message(SMALL_COVER_V5) {
                message(BASE) { string(PARAM, "misplaced") }
                message(AD_INFO) { varint(IS_AD, 1) }
            }
        }
        val nature = card(SMALL_COVER_V5, "nature") { varint(NATURE_AD, 1) }
        val expected = reply(organic, kept, misplaced)
        for (item in 1..12) {
            val flagged = card(item, "flagged") { varint(IS_AD, 1) }
            assertArrayEquals("item $item", expected, edit(reply(organic, flagged, kept, nature, misplaced)))
        }
    }
}
