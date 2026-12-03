package io.github.bilipure.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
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

private val CARD_TYPES = mapOf(
    "unknown" to 0L, "ogv_grade" to 1L, "up_protection" to 2L, "cm" to 3L, "up_selection" to 4L,
    "operation" to 5L, "vote" to 6L, "esports_grade" to 7L, "quiz" to 8L,
)
private val DROPPED_CARDS = setOf("cm", "operation")

class ReplyAdTest {
    private val adVideo = listFixture(RPC, "ad-video")
    private val plain = listFixture(RPC, "plain")

    private fun edit(bytes: ByteArray) = replyAd.mossEdit(RPC, bytes)

    private fun comments(reply: ProtoMessage): List<ProtoMessage> =
        intArrayOf(REPLIES, TOP_REPLIES, UP_TOP, ADMIN_TOP, VOTE_TOP).flatMap(reply::messages)

    private fun urlEntries(comment: ProtoMessage): List<ProtoMessage> =
        intArrayOf(CONTENT, TRANSLATED_CONTENT).flatMap(comment::messages).flatMap { it.messages(URLS) }

    private fun urlOf(entry: ProtoMessage) = entry.message(ENTRY_VALUE)!!

    private fun adLinks(reply: ProtoMessage) = comments(reply).flatMap(::urlEntries).map(::urlOf).filter { url ->
        (url.message(URL_EXTRA)?.varint(GOODS_CM_CONTROL) ?: 0L) != 0L
    }

    private fun extras(reply: ProtoMessage, field: Int) =
        reply.messages(field).flatMap(::urlEntries).map(::urlOf).count { it.has(URL_EXTRA) }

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

    private fun comment(id: Long, vararg links: ProtoWriter.() -> Unit, control: (ProtoWriter.() -> Unit)? = null) = proto {
        varint(ID, id)
        message(CONTENT) {
            string(MESSAGE, "text $id")
            links.forEach { it() }
        }
        message(TRANSLATED_CONTENT) {
            string(MESSAGE, "translated $id")
            links.forEach { it() }
        }
        if (control != null) message(REPLY_CONTROL, control)
    }

    private val cmControl: ProtoWriter.() -> Unit = {
        string(GOODS_PREFETCHED_CACHE, """{"ad_content":{"is_ad":1}}""")
        varint(GOODS_CM_CONTROL, 1)
    }

    @Test
    fun thePlainRealPageHasNothingToRemoveAndComesBackAsTheSameArray() {
        assertSame(plain, edit(plain))
    }

    @Test
    fun theRealPageOfTheAdVideoLosesTheAdPayloadOfTheUpsPinnedCommentAndNothingElse() {
        val before = ProtoMessage.parse(adVideo)
        assertEquals(4, adLinks(before).size)
        val out = edit(adVideo)
        assertNotSame(adVideo, out)
        val after = ProtoMessage.parse(out)
        assertEquals(0, adLinks(after).size)

        for (field in intArrayOf(CM, NOTICE, OPERATION, OPERATION_V2, SUBJECT_TOP_CARDS)) assertFalse(field.toString(), before.has(field))
        assertEquals(20, before.messages(REPLIES).size)
        assertEquals(20, after.messages(REPLIES).size)
        assertEquals(1, after.messages(TOP_REPLIES).size)
        assertEquals(1, after.messages(UP_TOP).size)
        assertSameBytes(before.messages(REPLIES).map { it.toByteArray() }, after.messages(REPLIES).map { it.toByteArray() })
        assertEquals(extras(before, REPLIES), extras(after, REPLIES))
        assertTrue(extras(after, REPLIES) > 0)
        assertEquals(before.message(CURSOR)!!.toByteArray().toList(), after.message(CURSOR)!!.toByteArray().toList())

        for (field in intArrayOf(UP_TOP, TOP_REPLIES)) {
            val pinnedBefore = before.messages(field).single()
            val pinned = after.messages(field).single()
            assertEquals(pinnedBefore.varint(ID), pinned.varint(ID))
            val entries = urlEntries(pinned)
            assertEquals(2, entries.size)
            for ((entry, original) in entries.zip(urlEntries(pinnedBefore))) {
                assertEquals(original.string(1), entry.string(1))
                assertEquals("疯狂水世界！启动！", urlOf(entry).string(URL_TITLE))
                assertEquals(urlOf(original).string(URL_PREFIX_ICON), urlOf(entry).string(URL_PREFIX_ICON))
                assertFalse(urlOf(entry).has(URL_EXTRA))
                assertTrue(urlOf(original).has(URL_EXTRA))
            }
            assertEquals(pinnedBefore.message(CONTENT)!!.string(MESSAGE), pinned.message(CONTENT)!!.string(MESSAGE))
            assertEquals(pinnedBefore.message(TRANSLATED_CONTENT)!!.string(MESSAGE), pinned.message(TRANSLATED_CONTENT)!!.string(MESSAGE))
            assertFalse(pinned.message(REPLY_CONTROL)!!.has(CM_RECOMMEND_COMPONENT))
        }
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
        assertTrue(out.has(UP_TOP))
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
    fun aTopCardWithoutATypeStays() {
        val reply = proto { message(SUBJECT_TOP_CARDS) { string(2, "typeless") } }
        assertSame(reply, edit(reply))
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
        assertEquals(6, comments(out).size)
        for (comment in comments(out)) {
            val id = comment.varint(ID)
            val replyControl = comment.message(REPLY_CONTROL)!!
            assertFalse("comment $id", replyControl.has(CM_RECOMMEND_COMPONENT))
            assertEquals("comment $id", 1L, replyControl.varint(SUPPORT_SHARE))
            assertEquals("text $id", comment.message(CONTENT)!!.string(MESSAGE))
        }
    }

    @Test
    fun aCommentWithoutReplyControlOrWithoutTheComponentComesBackAsTheSameArray() {
        val reply = proto {
            message(REPLIES, comment(1))
            message(UP_TOP, comment(2, control = { varint(SUPPORT_SHARE, 1) }))
        }
        assertSame(reply, edit(reply))
    }

    @Test
    fun aLinkUnderCommercialControlLosesItsExtraAndStaysALink() {
        val reply = proto { message(UP_TOP, comment(9, link("game", cmControl))) }
        val out = ProtoMessage.parse(edit(reply))
        val entry = urlEntries(out.messages(UP_TOP).single())
        assertEquals(2, entry.size)
        for (e in entry) {
            assertEquals("https://b23.tv/game", e.string(1))
            assertEquals("game", urlOf(e).string(URL_TITLE))
            assertEquals("https://example.com/game.png", urlOf(e).string(URL_PREFIX_ICON))
            assertFalse(urlOf(e).has(URL_EXTRA))
        }
    }

    @Test
    fun linksWithoutCommercialControlKeepTheirExtra() {
        val wordSearch: ProtoWriter.() -> Unit = { varint(IS_WORD_SEARCH, 1) }
        val goods: ProtoWriter.() -> Unit = { varint(GOODS_ITEM_ID, 42) }
        val explicitOff: ProtoWriter.() -> Unit = { varint(GOODS_CM_CONTROL, 0) }
        val reply = proto {
            message(REPLIES, comment(1, link("search", wordSearch), link("goods", goods), link("off", explicitOff), link("plain", null)))
        }
        assertSame(reply, edit(reply))
    }

    @Test
    fun onlyTheCommercialLinkOfACommentWithSeveralLinksLosesItsExtra() {
        val reply = proto {
            message(REPLIES, comment(1, link("search") { varint(IS_WORD_SEARCH, 1) }, link("game", cmControl), link("plain", null)))
        }
        val out = ProtoMessage.parse(edit(reply))
        val urls = urlEntries(out.messages(REPLIES).single()).map(::urlOf)
        assertEquals(listOf("search", "game", "plain", "search", "game", "plain"), urls.map { it.string(URL_TITLE) })
        assertEquals(listOf(true, false, false, true, false, false), urls.map { it.has(URL_EXTRA) })
    }

    @Test
    fun theEnabledFeatureEditsTheRealPageAndCountsAHitTheDisabledOneLeavesItAlone() {
        val on = routerFor(replyAd, enabled = true)
        val out = on.applyMoss(RPC, adVideo)
        assertNotSame(adVideo, out)
        assertEquals(0, adLinks(ProtoMessage.parse(out)).size)
        assertEquals(HookStatus.Active(1), on.statusOf(replyAd))
        val off = routerFor(replyAd, enabled = false)
        assertSame(adVideo, off.applyMoss(RPC, adVideo))
        assertEquals(HookStatus.Off, off.statusOf(replyAd))
    }

    @Test
    fun theFeatureIsAnAdFeatureOnByDefault() {
        assertSame(replyAd, Features.byKey(Features.REPLY_AD))
        assertEquals(Category.AD, replyAd.category)
        assertTrue(replyAd.defaultOn)
        assertEquals(listOf(RPC), replyAd.rules.map { it.route })
    }
}
