package io.github.bilienhancer.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MAIN_LIST = "bilibili.main.community.reply.v1.Reply/MainList"
private const val FOLD_LIST = "bilibili.main.community.reply.v1.Reply/FoldList"
private const val HOTSPOT_PAGE = "bilibili.main.community.reply.v1.Reply/HotspotPage"

private const val FOLD_REPLIES = 1
private const val FOLD_SUBJECT_CONTROL = 4
private const val HOTSPOT_REPLIES = 5
private const val REPLIES = 2
private const val SUBJECT_CONTROL = 3
private const val UP_TOP = 4
private const val TOP_REPLIES = 14

private const val SUB_REPLIES = 1
private const val MID = 5
private const val MEMBER = 13
private const val LEVEL = 5
private const val UP_MID = 1

private const val PLAIN_UP = 1936806742L
private val PLAIN_LV2_ROOTS = setOf(1000000000000006L, 1000000000000015L, 1000000000000018L, 1000000000000019L)
private const val PLAIN_LV0_ROOT = 1000000000000007L
private const val PLAIN_LV3_ROOT = 300000023L
private const val PLAIN_LV4_STRANGER = 1000000000000020L

class ReplyLevelTest {
    private val plain = listFixture(MAIN_LIST, "plain")
    private val setting = replyLevel.setting as IntSetting

    @After
    fun resetSetting() {
        setting.value = setting.default
    }

    private fun mainByLevel(bytes: ByteArray, min: Int) = filterMainList(bytes, levelFilter(min), pinnedRoots = false)

    private fun roots(reply: ProtoMessage) = reply.messages(REPLIES).map { it.varint(MID) }

    private fun subReplyMids(reply: ProtoMessage, field: Int = REPLIES) =
        reply.messages(field).flatMap { root -> root.messages(SUB_REPLIES).map { it.varint(MID) } }

    private fun comment(mid: Long, level: Int?, vararg subs: ByteArray, withMember: Boolean = true) = proto {
        varint(MID, mid)
        if (withMember) message(MEMBER) { if (level != null) varint(LEVEL, level.toLong()) }
        subs.forEach { message(SUB_REPLIES, it) }
    }

    private fun sub(mid: Long, level: Int?) = comment(mid, level)

    private fun subject(upMid: Long) = proto { varint(UP_MID, upMid) }

    @Test
    fun minFiveOnThePlainPageKeepsTheUpsSubRepliesAndPinnedCommentButDropsTheOtherLevelFourSubReply() {
        val before = ProtoMessage.parse(plain)
        val after = ProtoMessage.parse(mainByLevel(plain, 5))
        assertTrue(PLAIN_LV4_STRANGER in subReplyMids(before))
        assertFalse(PLAIN_LV4_STRANGER in subReplyMids(after))
        assertEquals(subReplyMids(before).filter { it != PLAIN_LV4_STRANGER }, subReplyMids(after))
        assertEquals(8, subReplyMids(after).count { it == PLAIN_UP })
        val lowRoots = roots(before).filterNot { it in PLAIN_LV2_ROOTS + PLAIN_LV0_ROOT + PLAIN_LV3_ROOT }
        assertEquals(lowRoots, roots(after))
        assertEquals(14, roots(after).size)
        for (field in intArrayOf(UP_TOP, TOP_REPLIES)) {
            assertEquals(listOf<Long?>(PLAIN_UP), after.messages(field).map { it.varint(MID) })
        }
    }

    @Test
    fun missingLevelCountsAsZeroButTheUploaderAndCommentsWithoutAMemberStay() {
        val reply = proto {
            message(SUBJECT_CONTROL, subject(7))
            message(REPLIES, comment(7, null))
            message(REPLIES, comment(8, null))
            message(REPLIES, comment(10, null, withMember = false))
            message(REPLIES, comment(9, 6, sub(7, 1), sub(8, 1), sub(9, 6)))
        }
        val out = ProtoMessage.parse(mainByLevel(reply, 2))
        assertEquals(listOf<Long?>(7, 10, 9), roots(out))
        assertEquals(listOf<Long?>(7, 9), subReplyMids(out))
    }

    @Test
    fun foldListDropsLowLevelCommentsAndSubRepliesWhileKeepingTheUploader() {
        setting.value = 4
        val fold = proto {
            message(FOLD_SUBJECT_CONTROL, subject(7))
            message(FOLD_REPLIES, comment(7, 1))
            message(FOLD_REPLIES, comment(8, 2))
            message(FOLD_REPLIES, comment(9, 5, sub(7, 1), sub(10, 2), sub(11, 4)))
        }

        val (after, blocked) = Blocked.tally { replyLevel.mossEdit(FOLD_LIST, fold) }
        val parsed = ProtoMessage.parse(after)

        assertEquals(2L, blocked)
        assertEquals(listOf<Long?>(7, 9), parsed.messages(FOLD_REPLIES).map { it.varint(MID) })
        assertEquals(listOf<Long?>(7, 11), subReplyMids(parsed, FOLD_REPLIES))
    }

    @Test
    fun hotspotPageDropsLowLevelCommentsAndSubRepliesButNotTheUpOrCommentsWithoutMember() {
        setting.value = 4
        val section = proto { varint(3, 9_001L); varint(4, 1L) }
        replyLevel.mossEdit(
            "bilibili.main.community.reply.v1.Reply/MainList",
            proto { message(SUBJECT_CONTROL) { varint(UP_MID, 7) }; message(REPLIES, section + comment(9, 5)) },
        )
        val hotspot = proto {
            string(1, "热点标题")
            message(HOTSPOT_REPLIES, section + comment(8, 2))
            message(HOTSPOT_REPLIES, comment(7, 2))
            message(HOTSPOT_REPLIES, comment(10, null, withMember = false))
            message(HOTSPOT_REPLIES, comment(9, 5, sub(11, 2), sub(12, 4)))
        }

        val (after, blocked) = Blocked.tally { replyLevel.mossEdit(HOTSPOT_PAGE, hotspot) }
        val parsed = ProtoMessage.parse(after)

        assertEquals(2L, blocked)
        assertEquals("热点标题", parsed.string(1))
        assertEquals(listOf<Long?>(7, 10, 9), parsed.messages(HOTSPOT_REPLIES).map { it.varint(MID) })
        assertEquals(listOf<Long?>(12), subReplyMids(parsed, HOTSPOT_REPLIES))

        // The page does not name the UP, so while nothing else did either, nobody is dropped.
        val unknown = proto { message(HOTSPOT_REPLIES, proto { varint(3, 9_002L); varint(4, 1L) } + comment(8, 2)) }
        assertEquals(1, ProtoMessage.parse(replyLevel.mossEdit(HOTSPOT_PAGE, unknown)).messages(HOTSPOT_REPLIES).size)
    }
}
