package io.github.bilienhancer.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MAIN_LIST = "bilibili.main.community.reply.v1.Reply/MainList"
private const val DETAIL_LIST = "bilibili.main.community.reply.v1.Reply/DetailList"
private const val DIALOG_LIST = "bilibili.main.community.reply.v1.Reply/DialogList"

private const val REPLIES = 2
private const val UP_TOP = 4
private const val TOP_REPLIES = 14

private const val SUB_REPLIES = 1
private const val MID = 5
private const val MEMBER = 13
private const val NAME = 2

private const val PLAIN_UP = 1936806742L
private const val PLAIN_UP_NAME = "阿哲眼镜店"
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
    fun aKeywordInOtherCaseDropsOnlyTheMatchingRoot() {
        block("USER0008")
        val before = ProtoMessage.parse(plain)
        val after = ProtoMessage.parse(edit(MAIN_LIST, plain))
        assertEquals(20, roots(before).size)
        assertTrue(PLAIN_USER_8 in roots(before))
        assertEquals(roots(before).filterNot { it == PLAIN_USER_8 }, roots(after))
        assertSameBytes(
            before.messages(REPLIES).filter { it.varint(MID) != PLAIN_USER_8 }.map { it.toByteArray() },
            after.messages(REPLIES).map { it.toByteArray() },
        )
        for (field in intArrayOf(UP_TOP, TOP_REPLIES)) assertSameBytes(before.messages(field).map { it.toByteArray() }, after.messages(field).map { it.toByteArray() })
    }

    @Test
    fun blockingTheUpDropsTheirPinnedCommentsAndEverySubReply() {
        block(PLAIN_UP_NAME)
        val before = ProtoMessage.parse(plain)
        val after = ProtoMessage.parse(edit(MAIN_LIST, plain))
        assertEquals(listOf<Long?>(PLAIN_UP), roots(before, UP_TOP))
        assertEquals(listOf<Long?>(PLAIN_UP), roots(before, TOP_REPLIES))
        assertEquals(emptyList<Long?>(), roots(after, UP_TOP))
        assertEquals(emptyList<Long?>(), roots(after, TOP_REPLIES))
        assertEquals(8, subReplyMids(before).count { it == PLAIN_UP })
        assertEquals(subReplyMids(before).filter { it != PLAIN_UP }, subReplyMids(after))
        assertEquals(roots(before), roots(after))
    }

    @Test
    fun aKeywordMatchesAnywhereInTheNameAndAnyListedKeywordCounts() {
        block("  er0008 \n\n哲眼\n")
        val after = ProtoMessage.parse(edit(MAIN_LIST, plain))
        assertEquals(19, roots(after).size)
        assertFalse(PLAIN_USER_8 in roots(after))
        assertEquals(emptyList<Long?>(), roots(after, UP_TOP))
        assertFalse(PLAIN_UP in subReplyMids(after))
    }

    @Test
    fun withNothingListedOrNothingMatchingTheArrayComesBackTheSame() {
        assertSame(plain, edit(MAIN_LIST, plain))
        block("no such user zzz")
        assertSame(plain, edit(MAIN_LIST, plain))
        val detail = proto { message(3, comment(1, "a", sub(2, "b"))) }
        assertSame(detail, edit(DETAIL_LIST, detail))
        val dialog = proto { message(3, comment(1, "a")) }
        assertSame(dialog, edit(DIALOG_LIST, dialog))
        block("")
        assertSame(plain, edit(MAIN_LIST, plain))
    }

    @Test
    fun aCommentWithoutAMemberOrWithoutANameIsKept() {
        block("a")
        val reply = proto {
            message(REPLIES, comment(10, null, withMember = false))
            message(REPLIES, comment(11, null))
            message(REPLIES, comment(12, "a"))
            message(REPLIES, comment(13, "x", comment(14, null, withMember = false), sub(15, null), sub(16, "a")))
        }
        val out = ProtoMessage.parse(edit(MAIN_LIST, reply))
        assertEquals(listOf<Long?>(10, 11, 13), roots(out))
        assertEquals(listOf<Long?>(14, 15), subReplyMids(out))
    }

    @Test
    fun everyPinnedListLosesItsBlockedRootsAndSubRepliesAndKeepsTheRest() {
        block("bad")
        val reply = proto {
            for (field in intArrayOf(UP_TOP, 5, 6, TOP_REPLIES)) {
                message(field, comment(field * 10L, "good", sub(1, "bad guy"), sub(2, "fine")))
                message(field, comment(field * 10L + 1, "BAD"))
            }
        }
        val out = ProtoMessage.parse(edit(MAIN_LIST, reply))
        for (field in intArrayOf(UP_TOP, 5, 6, TOP_REPLIES)) {
            assertEquals("list $field", listOf<Long?>(field * 10L), roots(out, field))
            assertEquals("list $field", listOf<Long?>(2), subReplyMids(out, field))
        }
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
    fun dialogListDropsTheBlockedRepliesAndKeepsTheOtherFields() {
        block("bad")
        val reply = proto {
            message(1) { varint(1, 99) }
            message(2) { varint(1, 5) }
            message(3, comment(1, "ok"))
            message(3, comment(2, "bad"))
            message(3, comment(5, "bad up"))
            message(3, comment(3, null, withMember = false))
            message(3, comment(4, "fine"))
        }
        val out = ProtoMessage.parse(edit(DIALOG_LIST, reply))
        assertEquals(listOf<Long?>(1, 3, 4), roots(out, 3))
        assertEquals(99L, out.message(1)!!.varint(1))
        assertEquals(5L, out.message(2)!!.varint(1))
    }

    @Test
    fun theRulesFollowTheSettingThroughConfigAndStopWhenTheTextGoes() {
        assertTrue(config.reload(flags(strings = mapOf("reply_block_names" to "User0008"))))
        assertEquals(listOf("User0008"), setting.value)
        assertEquals(19, roots(ProtoMessage.parse(edit(MAIN_LIST, plain))).size)
        assertTrue(config.reload(flags(strings = mapOf("reply_block_names" to "User0008\nUser0007xxxxxxx"))))
        assertEquals(18, roots(ProtoMessage.parse(edit(MAIN_LIST, plain))).size)
        assertTrue(config.reload(flags()))
        assertSame(plain, edit(MAIN_LIST, plain))
    }

    @Test
    fun theFeatureIsOffByDefaultWithALinesSettingAndRoutesTheThreeLists() {
        assertSame(replyBlock, Features.byKey(Features.REPLY_BLOCK))
        assertEquals("reply_block", replyBlock.key)
        assertFalse(replyBlock.defaultOn)
        assertEquals(Category.COMMENTS, replyBlock.category)
        assertEquals(listOf(MAIN_LIST, DETAIL_LIST, DIALOG_LIST), replyBlock.rules.map { it.route })
        assertEquals("reply_block_names", setting.key)
        assertTrue(Features.all.indexOf(replyBlock) > Features.all.indexOf(replyLevel))
    }

    @Test
    fun theEnabledFeatureEditsThePageAndTheDisabledOneLeavesItAlone() {
        val on = routerFor(replyBlock, enabled = true)
        block("User0008")
        assertNotSame(plain, on.applyMoss(MAIN_LIST, plain))
        assertEquals(HookStatus.Active(1), on.statusOf(replyBlock))
        val off = routerFor(replyBlock, enabled = false)
        assertSame(plain, off.applyMoss(MAIN_LIST, plain))
    }

    @Test
    fun aSlashedLineIsARegexSearchedCaseInsensitivelyAndAnchorsAreTheUsers() {
        block("/^USER0008/")
        assertEquals(19, roots(ProtoMessage.parse(edit(MAIN_LIST, plain))).size)
        assertFalse(PLAIN_USER_8 in roots(ProtoMessage.parse(edit(MAIN_LIST, plain))))
        block("/^User0008xxxxxxxx$/")
        assertFalse(PLAIN_USER_8 in roots(ProtoMessage.parse(edit(MAIN_LIST, plain))))
        block("/^0008/")
        assertSame(plain, edit(MAIN_LIST, plain))
        block("/er0.08/")
        assertFalse(PLAIN_USER_8 in roots(ProtoMessage.parse(edit(MAIN_LIST, plain))))
    }

    @Test
    fun aRegexThatDoesNotCompileIsSkippedAndTheOtherLinesStillApply() {
        block("/[/\nUser0008")
        assertEquals(19, roots(ProtoMessage.parse(edit(MAIN_LIST, plain))).size)
        block("/[/\n/^User0008/")
        assertFalse(PLAIN_USER_8 in roots(ProtoMessage.parse(edit(MAIN_LIST, plain))))
    }

    @Test
    fun withOnlyBrokenRegexesTheArrayComesBackTheSame() {
        block("/[/\n/(/")
        assertEquals(2, setting.value.size)
        assertSame(plain, edit(MAIN_LIST, plain))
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

    @Test
    fun theCompiledLinesFollowTheListWhenConfigReplacesIt() {
        block("/^User0008/")
        assertFalse(PLAIN_USER_8 in roots(ProtoMessage.parse(edit(MAIN_LIST, plain))))
        block("/^zzz/")
        assertSame(plain, edit(MAIN_LIST, plain))
        block("/^User0008xxxxxxxx$/")
        assertFalse(PLAIN_USER_8 in roots(ProtoMessage.parse(edit(MAIN_LIST, plain))))
        block("")
        assertSame(plain, edit(MAIN_LIST, plain))
    }

    @Test
    fun theSettingFlagsOnlyBrokenRegexLinesByTheirNumberInTheRawText() {
        assertEquals(listOf(2, 5), setting.invalidLines("a\n/[/\n\n//\n  /(/  \n/ok/"))
        assertEquals(emptyList<Int>(), setting.invalidLines("a\n/a/\n\na/b"))
        assertEquals(emptyList<Int>(), setting.invalidLines(""))
        assertEquals(emptyList<Int>(), LinesSetting("k", "t", "h").invalidLines("/[/\n(\n"))
    }
}
