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
private const val SUB_REPLIES = 1
private const val MID = 5
private const val CONTENT = 12
private const val MESSAGE = 1
private const val MEMBER = 13
private const val NAME = 2

class ReplyKeywordTest {
    private val plain = listFixture(MAIN_LIST, "plain")
    private val setting = replyKeyword.setting as LinesSetting
    private val config = Config(Features.all)

    @After
    fun resetSetting() {
        setting.value = emptyList()
    }

    private fun block(text: String) {
        config.reload(flags(strings = mapOf("reply_block_words" to text)))
    }

    private fun roots(reply: ProtoMessage, field: Int = REPLIES) = reply.messages(field).map { it.varint(MID) }

    private fun texts(reply: ProtoMessage) = reply.messages(REPLIES).map { it.message(CONTENT)?.string(MESSAGE) }

    private fun comment(mid: Long, text: String?, vararg subs: ByteArray, name: String = "user") = proto {
        varint(MID, mid)
        if (text != null) message(CONTENT) { string(MESSAGE, text) }
        message(MEMBER) { string(NAME, name) }
        subs.forEach { message(SUB_REPLIES, it) }
    }

    private fun edit(rpc: String, bytes: ByteArray) = replyKeyword.mossEdit(rpc, bytes)

    @Test
    fun aKeywordInTheTextDropsOnlyTheCommentsThatContainIt() {
        val before = ProtoMessage.parse(plain)
        val matching = texts(before).count { it != null && "眼镜" in it }
        assertTrue(matching in 1 until texts(before).size)
        block("眼镜")
        val after = ProtoMessage.parse(edit(MAIN_LIST, plain))
        assertEquals(texts(before).filterNot { it != null && "眼镜" in it }, texts(after))
    }

    @Test
    fun theKeywordIsMatchedInTheTextNotTheName() {
        val reply = proto {
            message(REPLIES, comment(1, "hello", name = "spam"))
            message(REPLIES, comment(2, "SPAM here", name = "ok"))
        }
        block("spam")
        assertEquals(listOf<Long?>(1), roots(ProtoMessage.parse(edit(MAIN_LIST, reply))))
    }

    @Test
    fun pinnedCommentsSubRepliesAndRegexesFollowTheSameRules() {
        val reply = proto {
            message(UP_TOP, comment(1, "广告位招租"))
            message(REPLIES, comment(2, "fine", comment(3, "加微信 abc123"), comment(4, "ok")))
            message(REPLIES, comment(5, null))
        }
        block("/加.{0,2}信/\n招租")
        val out = ProtoMessage.parse(edit(MAIN_LIST, reply))
        assertEquals(emptyList<Long?>(), roots(out, UP_TOP))
        assertEquals(listOf<Long?>(2, 5), roots(out))
        assertEquals(listOf<Long?>(4), out.messages(REPLIES).first().messages(SUB_REPLIES).map { it.varint(MID) })
    }

    @Test
    fun detailAndDialogListsDropMatchingReplies() {
        block("bad")
        val detail = proto { message(3, comment(1, "bad root", comment(2, "ok"), comment(3, "bad"))) }
        val root = ProtoMessage.parse(edit(DETAIL_LIST, detail)).message(3)!!
        assertEquals(1L, root.varint(MID))
        assertEquals(listOf<Long?>(2), root.messages(SUB_REPLIES).map { it.varint(MID) })
        val dialog = proto {
            message(3, comment(1, "ok"))
            message(3, comment(2, "Bad"))
        }
        assertEquals(listOf<Long?>(1), roots(ProtoMessage.parse(edit(DIALOG_LIST, dialog)), 3))
    }

    @Test
    fun withNothingListedOrOnlyBrokenRegexesTheArrayComesBackTheSame() {
        assertSame(plain, edit(MAIN_LIST, plain))
        block("/[/")
        assertSame(plain, edit(MAIN_LIST, plain))
        assertEquals(listOf(1), setting.invalidLines("/[/\nok"))
    }

    @Test
    fun theNameAndKeywordListsAreSeparate() {
        block("眼镜")
        assertSame(plain, replyBlock.mossEdit(MAIN_LIST, plain))
        assertNotSame(plain, edit(MAIN_LIST, plain))
    }

    @Test
    fun theFeatureIsOffByDefaultAndSitsAfterTheNameBlock() {
        assertSame(replyKeyword, Features.byKey(Features.REPLY_KEYWORD))
        assertFalse(replyKeyword.defaultOn)
        assertEquals(Category.COMMENTS, replyKeyword.category)
        assertEquals("reply_block_words", setting.key)
        assertEquals(listOf(MAIN_LIST, DETAIL_LIST, DIALOG_LIST), replyKeyword.rules.map { it.route })
        assertEquals(Features.all.indexOf(replyBlock) + 1, Features.all.indexOf(replyKeyword))
    }
}

class LinesEntriesTest {
    @Test
    fun anEntryIsAddedTrimmedAtTheEndOnceAndABlankOneIsNot() {
        assertEquals(listOf("a", "b"), LinesSetting.added(listOf("a"), "  b "))
        assertEquals(listOf("a"), LinesSetting.added(listOf("a"), "a"))
        assertEquals(listOf("Spam"), LinesSetting.added(listOf("Spam"), "sPAM"))
        assertEquals(listOf("a"), LinesSetting.added(listOf("a"), "  "))
    }

    @Test
    fun theEntriesAreStoredOnePerLineAndParseBack() {
        val text = LinesSetting.text(listOf("甲", "/a.b/"))
        assertEquals("甲\n/a.b/", text)
        assertEquals(listOf("甲", "/a.b/"), LinesSetting.parse(text))
    }

    @Test
    fun theKeywordListRejectsOnlyABrokenRegex() {
        val setting = replyKeyword.setting as LinesSetting
        assertTrue(setting.rejects(" /(/ "))
        assertFalse(setting.rejects("/a+/"))
        assertFalse(setting.rejects("("))
    }
}

class EntriesViewTest {
    private val entries = (1..20).map { "词$it" } + "Spam"

    @Test
    fun collapsedShowsTheTwelveNewestFirstAndOffersTheToggle() {
        val view = EntriesView(entries, "", expanded = false)
        assertEquals(listOf("Spam") + (20 downTo 10).map { "词$it" }, view.shown)
        assertEquals(21, view.total)
        assertTrue(view.toggles)
        assertFalse(view.filtering)
    }

    @Test
    fun expandedShowsAllNewestFirst() {
        assertEquals(entries.reversed(), EntriesView(entries, "  ", expanded = true).shown)
    }

    @Test
    fun typingFiltersEveryEntryIgnoringCollapseAndHidesTheToggle() {
        val view = EntriesView(entries, " 词1 ", expanded = false)
        assertEquals(listOf("词19", "词18", "词17", "词16", "词15", "词14", "词13", "词12", "词11", "词10", "词1"), view.shown)
        assertFalse(view.toggles)
        assertTrue(view.filtering)
        assertEquals("词1", view.query)
    }

    @Test
    fun anExactEntryExistsAndTheMatchIsFoundIgnoringCase() {
        val view = EntriesView(entries, "spam", expanded = false)
        assertEquals(listOf("Spam"), view.shown)
        assertTrue(view.exists)
        assertFalse(EntriesView(entries, "spa", expanded = false).exists)
        assertEquals(1, EntriesView(listOf("aSPAMb"), "spam", expanded = false).matchStart("aSPAMb"))
        assertEquals(-1, EntriesView(entries, "", expanded = false).matchStart("Spam"))
    }

    @Test
    fun aShortListHasNoToggle() {
        assertFalse(EntriesView(entries.take(12), "", expanded = false).toggles)
    }
}
