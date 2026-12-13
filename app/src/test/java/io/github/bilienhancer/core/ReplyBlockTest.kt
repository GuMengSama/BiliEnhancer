package io.github.bilienhancer.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test

private const val MAIN_LIST = "bilibili.main.community.reply.v1.Reply/MainList"
private const val DETAIL_LIST = "bilibili.main.community.reply.v1.Reply/DetailList"

private const val REPLIES = 2
private const val UP_TOP = 4

private const val SUB_REPLIES = 1
private const val MID = 5
private const val MEMBER = 13
private const val NAME = 2

private const val PLAIN_UP = 1936806742L
private const val PLAIN_USER_8 = 1000008L

class ReplyBlockTest {
    private val plain = listFixture(MAIN_LIST, "plain")
    private val setting = replyBlock.setting as LinesSetting
    private val config = Config(Features.all)

    @After
    fun resetSetting() {
        setting.value = emptyList()
    }

    private fun block(text: String) {
        config.reload(flags(strings = mapOf("reply_block_names" to text)))
    }

    private fun roots(reply: ProtoMessage, field: Int = REPLIES) = reply.messages(field).map { it.varint(MID) }

    private fun subReplyMids(reply: ProtoMessage, field: Int = REPLIES) =
        reply.messages(field).flatMap { root -> root.messages(SUB_REPLIES).map { it.varint(MID) } }

    private fun comment(mid: Long, name: String?, vararg subs: ByteArray, withMember: Boolean = true) = proto {
        varint(MID, mid)
        if (withMember) message(MEMBER) { if (name != null) string(NAME, name) }
        subs.forEach { message(SUB_REPLIES, it) }
    }

    private fun sub(mid: Long, name: String?) = comment(mid, name)

    private fun edit(rpc: String, bytes: ByteArray) = replyBlock.mossEdit(rpc, bytes)

    @Test
    fun aKeywordMatchesAnywhereInTheNameAndAnyListedKeywordCounts() {
        block("  er0008 \n\n哲眼\n")
        val after = ProtoMessage.parse(edit(MAIN_LIST, plain))
        assertEquals(19, roots(after).size)
        assertFalse(PLAIN_USER_8 in roots(after))
        assertEquals(emptyList<Long?>(), roots(after, UP_TOP))
        assertFalse(PLAIN_UP in subReplyMids(after))
        config.reload(flags())
        assertSame(plain, edit(MAIN_LIST, plain))
    }

    @Test
    fun detailListKeepsTheRootEvenWhenBlockedAndDropsTheBlockedRepliesIncludingTheUps() {
        block("bad")
        val reply = proto {
            message(2) { varint(1, 5) }
            message(3, comment(1, "bad root", sub(2, "ok"), sub(5, "bad up"), sub(3, "BAD"), sub(4, "fine")))
        }
        val root = ProtoMessage.parse(edit(DETAIL_LIST, reply)).message(3)!!
        assertEquals(1L, root.varint(MID))
        assertEquals(listOf<Long?>(2, 4), root.messages(SUB_REPLIES).map { it.varint(MID) })
        val noRoot = proto { message(2) { varint(1, 5) } }
        assertSame(noRoot, edit(DETAIL_LIST, noRoot))
    }

    @Test
    fun aRegexThatDoesNotCompileIsSkippedAndTheOtherLinesStillApply() {
        block("/[/\nUser0008")
        assertEquals(19, roots(ProtoMessage.parse(edit(MAIN_LIST, plain))).size)
        block("/[/\n/^User0008/")
        assertFalse(PLAIN_USER_8 in roots(ProtoMessage.parse(edit(MAIN_LIST, plain))))
    }

    @Test
    fun aDoubleSlashAndASlashInsideAreKeywordsNotRegexes() {
        val reply = proto {
            message(REPLIES, comment(1, "a//b"))
            message(REPLIES, comment(2, "a/b"))
            message(REPLIES, comment(3, "ab"))
            message(REPLIES, comment(4, "x"))
        }
        block("//")
        assertEquals(listOf<Long?>(2, 3, 4), roots(ProtoMessage.parse(edit(MAIN_LIST, reply))))
        block("a/b")
        assertEquals(listOf<Long?>(1, 3, 4), roots(ProtoMessage.parse(edit(MAIN_LIST, reply))))
    }
}
