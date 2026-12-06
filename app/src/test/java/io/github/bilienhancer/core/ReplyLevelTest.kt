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

private const val REPLIES = 2
private const val SUBJECT_CONTROL = 3
private const val UP_TOP = 4
private const val ADMIN_TOP = 5
private const val VOTE_TOP = 6
private const val TOP_REPLIES = 14
private val PINNED = intArrayOf(UP_TOP, ADMIN_TOP, VOTE_TOP, TOP_REPLIES)

private const val SUB_REPLIES = 1
private const val MID = 5
private const val MEMBER = 13
private const val LEVEL = 5
private const val UP_MID = 1

private const val AD_VIDEO_LV2 = 3
private val AD_VIDEO_LOW_ROOTS = setOf(1000000000000006L, 1000000000000014L, 1000000000000024L)

private const val PLAIN_UP = 1936806742L
private val PLAIN_LV2_ROOTS = setOf(1000000000000006L, 1000000000000015L, 1000000000000018L, 1000000000000019L)
private const val PLAIN_LV0_ROOT = 1000000000000007L
private const val PLAIN_LV3_ROOT = 300000023L
private const val PLAIN_LV4_STRANGER = 1000000000000020L

class ReplyLevelTest {
    private val adVideo = listFixture(MAIN_LIST, "ad-video")
    private val plain = listFixture(MAIN_LIST, "plain")
    private val setting = replyLevel.setting as IntSetting

    @After
    fun resetSetting() {
        setting.value = setting.default
    }

    private fun mainByLevel(bytes: ByteArray, min: Int) = filterMainList(bytes, levelFilter(min), pinnedRoots = false)

    private fun detailByLevel(bytes: ByteArray, min: Int) = filterDetailList(bytes, levelFilter(min))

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
    fun minThreeOnTheAdVideoDropsExactlyTheLevelTwoRoots() {
        val before = ProtoMessage.parse(adVideo)
        val after = ProtoMessage.parse(mainByLevel(adVideo, 3))
        val expected = roots(before).filterNot { it in AD_VIDEO_LOW_ROOTS }
        assertEquals(20 - AD_VIDEO_LV2, expected.size)
        assertEquals(expected, roots(after))
        assertSameBytes(
            before.messages(REPLIES).filter { it.varint(MID) !in AD_VIDEO_LOW_ROOTS }.map { it.toByteArray() },
            after.messages(REPLIES).map { it.toByteArray() },
        )
        for (field in PINNED) assertEquals(before.messages(field).map { it.toByteArray().toList() }, after.messages(field).map { it.toByteArray().toList() })
        assertEquals(before.message(SUBJECT_CONTROL)!!.toByteArray().toList(), after.message(SUBJECT_CONTROL)!!.toByteArray().toList())
    }

    @Test
    fun minThreeOnThePlainPageDropsExactlyTheLevelTwoRootsAndTheLevelZeroOne() {
        val before = ProtoMessage.parse(plain)
        val after = ProtoMessage.parse(mainByLevel(plain, 3))
        val dropped = PLAIN_LV2_ROOTS + PLAIN_LV0_ROOT
        assertEquals(5, roots(before).count { it in dropped })
        assertEquals(roots(before).filterNot { it in dropped }, roots(after))
        assertEquals(subReplyMids(before), subReplyMids(after))
        for (field in PINNED) assertEquals(before.messages(field).size, after.messages(field).size)
    }

    @Test
    fun minOneOnThePlainPageDropsOnlyTheRootWithAMemberButNoLevel() {
        val before = ProtoMessage.parse(plain)
        val after = ProtoMessage.parse(mainByLevel(plain, 1))
        assertEquals(roots(before).filterNot { it == PLAIN_LV0_ROOT }, roots(after))
        assertEquals(subReplyMids(before), subReplyMids(after))
    }

    @Test
    fun minOneOnTheAdVideoReturnsTheSameArray() {
        assertSame(adVideo, mainByLevel(adVideo, 1))
    }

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
    fun minSixKeepsTheUpsPinnedCommentsOnBothPages() {
        for (bytes in listOf(adVideo, plain)) {
            val before = ProtoMessage.parse(bytes)
            val after = ProtoMessage.parse(mainByLevel(bytes, 6))
            for (field in PINNED) assertEquals(before.messages(field).size, after.messages(field).size)
        }
    }

    @Test
    fun aCommentWithoutAMemberIsKept() {
        val reply = proto {
            message(SUBJECT_CONTROL, subject(1))
            message(REPLIES, comment(10, null, withMember = false))
            message(REPLIES, comment(11, 1, comment(12, null, withMember = false), sub(13, 1)))
        }
        val out = ProtoMessage.parse(mainByLevel(reply, 6))
        assertEquals(listOf<Long?>(10), roots(out))
        assertEquals(emptyList<Long?>(), subReplyMids(out))
    }

    @Test
    fun aMemberWithoutALevelIsLevelZeroAndTheUpIsKeptAtAnyLevel() {
        val reply = proto {
            message(SUBJECT_CONTROL, subject(7))
            message(REPLIES, comment(7, null))
            message(REPLIES, comment(8, null))
            message(REPLIES, comment(9, 6, sub(7, 1), sub(8, 1), sub(9, 6)))
        }
        val out = ProtoMessage.parse(mainByLevel(reply, 2))
        assertEquals(listOf<Long?>(7, 9), roots(out))
        assertEquals(listOf<Long?>(7, 9), subReplyMids(out))
    }

    @Test
    fun withoutASubjectControlNobodyIsTheUp() {
        val reply = proto { message(REPLIES, comment(7, 1)) }
        assertEquals(emptyList<Long?>(), roots(ProtoMessage.parse(mainByLevel(reply, 2))))
    }

    @Test
    fun everyPinnedListKeepsItsRootsAndFiltersItsSubReplies() {
        val reply = proto {
            message(SUBJECT_CONTROL, subject(1))
            for (field in PINNED) message(field, comment(field * 10L, 1, sub(1, 1), sub(2, 1), sub(3, 5)))
            message(REPLIES, comment(99, 5, sub(1, 1), sub(2, 1), sub(3, 5)))
        }
        val out = ProtoMessage.parse(mainByLevel(reply, 3))
        for (field in PINNED) {
            assertEquals("list $field", listOf<Long?>(field * 10L), out.messages(field).map { it.varint(MID) })
            assertEquals("list $field", listOf<Long?>(1, 3), subReplyMids(out, field))
        }
        assertEquals(listOf<Long?>(1, 3), subReplyMids(out))
    }

    @Test
    fun detailListKeepsALowLevelRootFiltersItsRepliesAndKeepsTheUpsReply() {
        val reply = proto {
            message(2, subject(5))
            message(3, comment(1, 1, sub(2, 1), sub(5, 1), sub(3, 3), sub(4, 6)))
        }
        val out = ProtoMessage.parse(detailByLevel(reply, 3))
        val root = out.message(3)!!
        assertEquals(1L, root.varint(MID))
        assertEquals(listOf<Long?>(5, 3, 4), root.messages(SUB_REPLIES).map { it.varint(MID) })
    }

    @Test
    fun detailListWithNothingToDropOrWithoutARootReturnsTheSameArray() {
        val clean = proto { message(3, comment(1, 1, sub(2, 3))) }
        assertSame(clean, detailByLevel(clean, 3))
        val noRoot = proto { message(2, subject(5)) }
        assertSame(noRoot, detailByLevel(noRoot, 3))
    }

    @Test
    fun theRuleReadsTheSettingValueAtCallTimeThroughConfig() {
        val config = Config(Features.all)
        val before = ProtoMessage.parse(plain)
        assertEquals(3, setting.value)
        assertEquals(20 - 5, roots(ProtoMessage.parse(replyLevel.mossEdit(MAIN_LIST, plain))).size)
        assertTrue(config.reload(flags(ints = mapOf("reply_level_min" to 6))))
        assertEquals(6, setting.value)
        val levelSix = before.messages(REPLIES).filter { it.message(MEMBER)?.varint(LEVEL) == 6L }.map { it.varint(MID) }
        assertEquals(levelSix, roots(ProtoMessage.parse(replyLevel.mossEdit(MAIN_LIST, plain))))
        val detail = proto { message(3, comment(1, 6, sub(2, 4), sub(3, 6))) }
        val root = ProtoMessage.parse(replyLevel.mossEdit(DETAIL_LIST, detail)).message(3)!!
        assertEquals(listOf<Long?>(3), root.messages(SUB_REPLIES).map { it.varint(MID) })
    }

    @Test
    fun theFeatureIsOffByDefaultWithALevelSettingAndRoutesTheTwoLists() {
        assertSame(replyLevel, Features.byKey(Features.REPLY_LEVEL))
        assertFalse(replyLevel.defaultOn)
        assertEquals(Category.COMMENTS, replyLevel.category)
        assertEquals(listOf(MAIN_LIST, DETAIL_LIST), replyLevel.rules.map { it.route })
        assertEquals(1..6, setting.values)
        assertEquals(3, setting.default)
        assertEquals("Lv4", setting.label(4))
    }

    @Test
    fun theEnabledFeatureEditsThePageAndTheDisabledOneLeavesItAlone() {
        val on = routerFor(replyLevel, enabled = true)
        assertNotSame(plain, on.applyMoss(MAIN_LIST, plain))
        assertEquals(HookStatus.Active(1), on.statusOf(replyLevel))
        val off = routerFor(replyLevel, enabled = false)
        assertSame(plain, off.applyMoss(MAIN_LIST, plain))
    }
}
