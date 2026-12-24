package io.github.bilienhancer.core

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class SearchAdTest {
    private val config = Config(Features.all)

    /** Each reply's rpc, the field its cards sit in and a captured reply without promoted cards. */
    private enum class Reply(val rpc: String, val items: Int, val fixture: String) {
        ALL("bilibili.polymer.app.search.v1.Search/SearchAll", 4, "iphone"),
        BY_TYPE("bilibili.polymer.app.search.v1.Search/SearchByType", 6, "no-result"),
    }

    private val video = 37
    private val cm = 25
    private val game = listOf(11, 29, 84)
    private val purchase = listOf(12)
    private val cheese = listOf(51)
    private val promoted = listOf(cm) + game + purchase + cheese
    private val keepable = mapOf("game" to game, "purchase" to purchase, "cheese" to cheese)

    @After
    fun resetSettings() {
        config.reload(flags())
    }

    private fun keep(vararg types: String) =
        config.reload(flags(strings = mapOf("search_ad_keep_types" to types.joinToString(","))))

    private fun card(vararg fields: Int) = proto {
        string(1, "bilibili://card/${fields.joinToString("-")}")
        fields.forEach { message(it) { string(1, "title") } }
    }

    private fun Reply.of(cards: List<ByteArray>) = proto {
        string(1, "trackid")
        cards.forEach { message(items, it) }
        string(9, "tail")
    }

    /** The reply loses exactly the cards not in [kept], in order, and counts each one. */
    private fun assertKept(kept: List<ByteArray>, cards: List<ByteArray>) {
        for (reply in Reply.entries) {
            val (after, count) = Blocked.tally { searchAd.mossEdit(reply.rpc, reply.of(cards)) }
            assertArrayEquals(reply.name, reply.of(kept), after)
            assertEquals(reply.name, (cards.size - kept.size).toLong(), count)
        }
    }

    private fun assertKeptFields(kept: List<Int>) {
        val fields = listOf(video) + promoted + video
        assertKept(fields.filter { it == video || it in kept }.map { card(it) }, fields.map { card(it) })
    }

    @Test
    fun byDefaultEveryPromotedCardLeaves() {
        config.reload(flags())
        assertKeptFields(emptyList())
    }

    @Test
    fun eachOptionKeepsItsOwnCardsOnly() {
        val setting = searchAd.setting as MultiChoiceSetting
        assertEquals(listOf("game" to "游戏", "purchase" to "会员购", "cheese" to "课堂"), setting.options.map { it.key to it.label })
        for ((type, fields) in keepable) {
            keep(type)
            assertKeptFields(fields)
        }
        keep("game", "cheese")
        assertKeptFields(game + cheese)
    }

    @Test
    fun anAdvertisersCardLeavesWhateverIsKept() {
        keep(*keepable.keys.toTypedArray())
        assertKeptFields(promoted - cm)
        for (field in promoted - cm) assertKept(emptyList(), listOf(card(field, cm), card(cm, field)))
    }

    @Test
    fun aReplyWithoutPromotedCardsComesBackAsItIs() {
        for (types in listOf(emptyList(), keepable.keys.toList())) {
            keep(*types.toTypedArray())
            for (reply in Reply.entries) {
                val captured = listFixture(reply.rpc, reply.fixture)
                assertSame("${reply.name} $types", captured, searchAd.mossEdit(reply.rpc, captured))
            }
        }
    }
}
