package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

private const val RPC = "bilibili.main.community.reply.v1.Reply/MainList"
private const val REPLIES = 2
private const val UP_TOP = 4
private const val TOP_REPLIES = 14

private const val ID = 2
private const val CONTENT = 12
private const val REPLY_CONTROL = 14
private const val TRANSLATED_CONTENT = 17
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
        assertArrayEquals(expected, edit(adVideo))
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
