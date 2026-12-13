package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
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
}
