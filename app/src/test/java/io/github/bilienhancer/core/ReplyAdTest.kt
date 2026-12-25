package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RPC = "bilibili.main.community.reply.v1.Reply/MainList"
private const val DETAIL_RPC = "bilibili.main.community.reply.v1.Reply/DetailList"
private const val FOLD_RPC = "bilibili.main.community.reply.v1.Reply/FoldList"
private const val HOTSPOT_RPC = "bilibili.main.community.reply.v1.Reply/HotspotPage"
private const val FOLD_REPLIES = 1
private const val REPLIES = 2
private const val DETAIL_ROOT = 3
private const val UP_TOP = 4
private const val HOTSPOT_REPLIES = 5
private const val TOP_REPLIES = 14

private const val SUB_REPLIES = 1
private const val ID = 2
private const val CONTENT = 12
private const val REPLY_CONTROL = 14
private const val TRANSLATED_CONTENT = 17
private const val CM_RECOMMEND_COMPONENT = 29
private const val MESSAGE = 1
private const val URLS = 5
private const val ENTRY_VALUE = 2
private const val URL_TITLE = 1
private const val URL_PREFIX_ICON = 3
private const val URL_EXTRA = 10
private const val GOODS_ITEM_ID = 1
private const val IS_WORD_SEARCH = 4
private const val GOODS_CM_CONTROL = 5

private const val PINNED_AD = 321977157985L

class ReplyAdTest {
    private val adVideo = listFixture(RPC, "ad-video")

    private fun edit(bytes: ByteArray) = replyAd.mossEdit(RPC, bytes)

    private fun ids(reply: ProtoMessage, field: Int): List<Long?> = reply.messages(field).map { it.varint(ID) }

    private fun link(title: String, extra: (ProtoWriter.() -> Unit)?): ProtoWriter.() -> Unit = {
        message(URLS) {
            string(1, "https://b23.tv/$title")
            message(ENTRY_VALUE) {
                string(URL_TITLE, title)
                string(URL_PREFIX_ICON, "https://example.com/$title.png")
                if (extra != null) message(URL_EXTRA, extra)
            }
        }
    }

    private fun comment(
        id: Long,
        content: List<ProtoWriter.() -> Unit>,
        translated: List<ProtoWriter.() -> Unit>,
        control: (ProtoWriter.() -> Unit)? = null,
    ) = proto {
        varint(ID, id)
        message(CONTENT) {
            string(MESSAGE, "text $id")
            content.forEach { it() }
        }
        message(TRANSLATED_CONTENT) {
            string(MESSAGE, "translated $id")
            translated.forEach { it() }
        }
        if (control != null) message(REPLY_CONTROL, control)
    }

    private fun comment(id: Long, vararg links: ProtoWriter.() -> Unit, control: (ProtoWriter.() -> Unit)? = null) =
        comment(id, links.toList(), links.toList(), control)

    @Test
    fun theRealPageOfTheAdVideoLosesTheUpsPinnedPaidCommentFromBothListsAndNothingElse() {
        val before = ProtoMessage.parse(adVideo)
        assertEquals(listOf<Long?>(PINNED_AD), ids(before, UP_TOP))
        assertEquals(listOf<Long?>(PINNED_AD), ids(before, TOP_REPLIES))
        val expected = ProtoMessage.edit(adVideo) {
            it.remove(UP_TOP)
            it.remove(TOP_REPLIES)
        }
        val (after, blocked) = Blocked.tally { edit(adVideo) }
        assertArrayEquals(expected, after)
        assertEquals(1L, blocked)
    }

    @Test
    fun duplicatePinnedCommentWithProductCardCountsOnce() {
        val pinned = comment(777L, control = { string(CM_RECOMMEND_COMPONENT, "{\"goods\":1}") })
        val reply = proto {
            message(UP_TOP, pinned)
            message(TOP_REPLIES, pinned)
        }
        val (after, blocked) = Blocked.tally { edit(reply) }
        val parsed = ProtoMessage.parse(after)
        assertFalse(parsed.message(UP_TOP)!!.message(REPLY_CONTROL)!!.has(CM_RECOMMEND_COMPONENT))
        assertFalse(parsed.message(TOP_REPLIES)!!.message(REPLY_CONTROL)!!.has(CM_RECOMMEND_COMPONENT))
        assertEquals(1L, blocked)
    }

    @Test
    fun foldedCommentsLoseThePaidOnesAndTheProductCards() {
        val paid = comment(1L, link("goods") { varint(GOODS_CM_CONTROL, 1) })
        val card = comment(2L, control = { string(CM_RECOMMEND_COMPONENT, "{}") })
        val plain = comment(3L, link("plain", null))
        val page = proto { listOf(paid, card, plain).forEach { message(FOLD_REPLIES, it) } }

        val (after, blocked) = Blocked.tally { replyAd.mossEdit(FOLD_RPC, page) }
        val reply = ProtoMessage.parse(after)

        assertEquals(listOf(2L, 3L), ids(reply, FOLD_REPLIES))
        assertFalse(reply.messages(FOLD_REPLIES).first().message(REPLY_CONTROL)!!.has(CM_RECOMMEND_COMPONENT))
        assertEquals(2L, blocked)
    }

    @Test
    fun hotspotPageDropsPaidCommentsAndClearsProductCardsWhileKeepingPageMeta() {
        val paid = comment(1L, link("goods") { varint(GOODS_CM_CONTROL, 1) })
        val card = comment(2L, control = { string(CM_RECOMMEND_COMPONENT, "{}") })
        val plain = comment(3L, link("plain", null))
        val page = proto {
            string(1, "热点标题")
            string(2, "热点描述")
            message(3) {
                varint(1, 1)
                string(2, "观点")
            }
            message(4) { string(3, "next-1") }
            listOf(paid, card, plain).forEach { message(HOTSPOT_REPLIES, it) }
            string(6, "刚刚更新")
            string(7, "https://example.com/icon.png")
        }

        val (after, blocked) = Blocked.tally { replyAd.mossEdit(HOTSPOT_RPC, page) }
        val reply = ProtoMessage.parse(after)

        assertEquals("热点标题", reply.string(1))
        assertEquals("next-1", reply.message(4)!!.string(3))
        assertEquals(listOf(2L, 3L), ids(reply, HOTSPOT_REPLIES))
        assertFalse(reply.messages(HOTSPOT_REPLIES).first().message(REPLY_CONTROL)!!.has(CM_RECOMMEND_COMPONENT))
        assertEquals(2L, blocked)
        assertSame(after, replyAd.mossEdit(HOTSPOT_RPC, after))
    }

    @Test
    fun detailListClearsProductCardOnRootAndLeavesSubRepliesAlone() {
        val sub = comment(2L, control = { string(CM_RECOMMEND_COMPONENT, "{\"goods\":2}") })
        val root = proto {
            varint(ID, 1L)
            message(SUB_REPLIES, sub)
            message(CONTENT) { string(MESSAGE, "root text") }
            message(REPLY_CONTROL) {
                varint(1, 1L)
                string(CM_RECOMMEND_COMPONENT, "{\"goods\":1}")
            }
        }
        val detail = proto { message(DETAIL_ROOT, root) }

        val (after, blocked) = Blocked.tally { replyAd.mossEdit(DETAIL_RPC, detail) }
        val parsedRoot = ProtoMessage.parse(after).message(DETAIL_ROOT)!!

        assertEquals(1L, parsedRoot.varint(ID))
        assertFalse(parsedRoot.message(REPLY_CONTROL)!!.has(CM_RECOMMEND_COMPONENT))
        assertTrue(parsedRoot.message(SUB_REPLIES)!!.message(REPLY_CONTROL)!!.has(CM_RECOMMEND_COMPONENT))
        assertEquals(1L, blocked)
        assertSame(after, replyAd.mossEdit(DETAIL_RPC, after))
    }

    @Test
    fun commentsWhoseLinksCarryNoCommercialControlStayAndComeBackAsTheSameArray() {
        val wordSearch: ProtoWriter.() -> Unit = { varint(IS_WORD_SEARCH, 1) }
        val goods: ProtoWriter.() -> Unit = { varint(GOODS_ITEM_ID, 42) }
        val explicitOff: ProtoWriter.() -> Unit = { varint(GOODS_CM_CONTROL, 0) }
        val reply = proto {
            message(REPLIES, comment(1, link("search", wordSearch), link("goods", goods), link("off", explicitOff), link("plain", null)))
            message(UP_TOP, comment(2, link("search", wordSearch)))
        }
        assertSame(reply, edit(reply))
    }
}
