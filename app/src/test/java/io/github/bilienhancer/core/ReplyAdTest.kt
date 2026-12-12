package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RPC = "bilibili.main.community.reply.v1.Reply/MainList"
private const val CURSOR = 1
private const val REPLIES = 2
private const val UP_TOP = 4
private const val ADMIN_TOP = 5
private const val VOTE_TOP = 6
private const val NOTICE = 7
private const val CM = 11
private const val OPERATION = 13
private const val TOP_REPLIES = 14
private const val OPERATION_V2 = 17
private const val SUBJECT_TOP_CARDS = 28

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
private const val GOODS_PREFETCHED_CACHE = 2
private const val IS_WORD_SEARCH = 4
private const val GOODS_CM_CONTROL = 5
private const val SUPPORT_SHARE = 12
private const val CM_RECOMMEND_COMPONENT = 29

private const val PINNED_AD = 321977157985L
private val LISTS = intArrayOf(REPLIES, UP_TOP, ADMIN_TOP, VOTE_TOP, TOP_REPLIES)

private val CARD_TYPES = mapOf(
    "unknown" to 0L, "ogv_grade" to 1L, "up_protection" to 2L, "cm" to 3L, "up_selection" to 4L,
    "operation" to 5L, "vote" to 6L, "esports_grade" to 7L, "quiz" to 8L,
)
private val DROPPED_CARDS = setOf("cm", "operation")

class ReplyAdTest {
    private val adVideo = listFixture(RPC, "ad-video")
    private val plain = listFixture(RPC, "plain")

    private fun edit(bytes: ByteArray) = replyAd.mossEdit(RPC, bytes)

    private fun comments(reply: ProtoMessage): List<ProtoMessage> = LISTS.flatMap(reply::messages)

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

    private val cmControl: ProtoWriter.() -> Unit = {
        string(GOODS_PREFETCHED_CACHE, """{"ad_content":{"is_ad":1}}""")
        varint(GOODS_CM_CONTROL, 1)
    }

    @Test
    fun thePlainRealPageHasNothingToRemoveAndComesBackAsTheSameArray() {
        assertSame(plain, edit(plain))
    }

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
    fun aCommentWithACommercialLinkIsRemovedFromEveryKindOfListAndTheOthersStayInOrder() {
        val reply = proto {
            for (field in LISTS) {
                message(field, comment(field * 10L + 1, link("search") { varint(IS_WORD_SEARCH, 1) }))
                message(field, comment(field * 10L + 2, link("game", cmControl)))
                message(field, comment(field * 10L + 3, link("plain", null)))
            }
        }
        val out = ProtoMessage.parse(edit(reply))
        for (field in LISTS) assertEquals("list $field", listOf(field * 10L + 1, field * 10L + 3), ids(out, field))
    }

    @Test
    fun aCommercialLinkInEitherContentOrTranslatedContentRemovesTheComment() {
        val ad = listOf(link("game", cmControl))
        val plain = listOf(link("plain", null))
        val reply = proto {
            message(REPLIES, comment(1, plain, plain))
            message(REPLIES, comment(2, plain + ad, plain))
            message(REPLIES, comment(3, plain, ad))
            message(REPLIES, comment(4, link("big") { varint(GOODS_CM_CONTROL, 300) }))
            message(REPLIES, comment(5, emptyList(), plain))
        }
        assertEquals(listOf<Long?>(1, 5), ids(ProtoMessage.parse(edit(reply)), REPLIES))
    }

    @Test
    fun theTopLevelAdFieldsAreClearedAndTheRestOfTheReplyStays() {
        val reply = adVideo + proto {
            message(NOTICE) { varint(1, 1) }
            message(CM) { message(1) { varint(1, 7) } }
            message(OPERATION) { varint(1, 2) }
            message(OPERATION_V2) { varint(1, 3) }
        }
        val out = ProtoMessage.parse(edit(reply))
        for (field in intArrayOf(NOTICE, CM, OPERATION, OPERATION_V2)) assertFalse(field.toString(), out.has(field))
        assertEquals(20, out.messages(REPLIES).size)
        assertTrue(out.has(CURSOR))
    }

    @Test
    fun onlyTheCmAndOperationTopCardsGo() {
        val cards = CARD_TYPES.entries.map { (name, type) -> proto { varint(1, type); string(2, name) } }
        val reply = proto {
            cards.forEach { message(SUBJECT_TOP_CARDS, it) }
            message(REPLIES, comment(7))
        }
        val out = ProtoMessage.parse(edit(reply))
        assertEquals(CARD_TYPES.keys - DROPPED_CARDS, out.messages(SUBJECT_TOP_CARDS).map { it.string(2) }.toSet())
        assertEquals(CARD_TYPES.size - DROPPED_CARDS.size, out.messages(SUBJECT_TOP_CARDS).size)
        assertEquals(1, out.messages(REPLIES).size)
    }

    @Test
    fun theRecommendComponentIsClearedFromEveryKindOfCommentWhichAllStay() {
        val control: ProtoWriter.() -> Unit = {
            varint(SUPPORT_SHARE, 1)
            string(CM_RECOMMEND_COMPONENT, """{"goods":1}""")
        }
        val reply = proto {
            message(REPLIES, comment(1, control = control))
            message(REPLIES, comment(2, control = control))
            message(TOP_REPLIES, comment(3, control = control))
            message(UP_TOP, comment(4, control = control))
            message(ADMIN_TOP, comment(5, control = control))
            message(VOTE_TOP, comment(6, control = control))
        }
        val out = ProtoMessage.parse(edit(reply))
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L), comments(out).sortedBy { it.varint(ID) }.map { it.varint(ID) })
        for (comment in comments(out)) {
            val id = comment.varint(ID)
            val replyControl = comment.message(REPLY_CONTROL)!!
            assertFalse("comment $id", replyControl.has(CM_RECOMMEND_COMPONENT))
            assertEquals("comment $id", 1L, replyControl.varint(SUPPORT_SHARE))
            assertEquals("text $id", comment.message(CONTENT)!!.string(MESSAGE))
        }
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
