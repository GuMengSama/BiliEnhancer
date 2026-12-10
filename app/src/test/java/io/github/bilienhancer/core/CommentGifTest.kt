package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SERVICE = "bilibili.main.community.reply.v1.Reply"

private const val MAIN_REPLIES = 2
private const val UP_TOP = 4
private const val TOP_REPLIES = 14
private const val DETAIL_ROOT = 3
private const val DIALOG_REPLIES = 3

private const val SUB_REPLIES = 1
private const val MID = 5
private const val CONTENT = 12
private const val TRANSLATED_CONTENT = 17
private const val MESSAGE = 1
private const val PICTURES = 9

private const val IMG_SRC = 1
private const val TOP_RIGHT_ICON = 5
private const val PLAY_GIF = 6
private const val PICTURE_BADGE = 7

private const val VIP_BADGE = "https://i0.hdslb.com/bfs/activity-plat/static/20230425/b66bfe4ccfd6bed05bdb54008ff5c7aa/0ufQJIxBvt.png"

class CommentGifTest {
    private fun edit(rpc: String) = commentGif.rules.filterIsInstance<Rule.Moss>().single { it.rpc == "$SERVICE/$rpc" }.edit

    private fun picture(src: String, playGif: Boolean = false, icon: String? = null, badge: String? = null) = proto {
        string(IMG_SRC, src)
        if (icon != null) string(TOP_RIGHT_ICON, icon)
        if (playGif) varint(PLAY_GIF, 1)
        if (badge != null) message(PICTURE_BADGE) { string(2, badge) }
    }

    private fun comment(mid: Long, vararg pictures: ByteArray, subs: List<ByteArray> = emptyList(), translated: ByteArray? = null) = proto {
        varint(MID, mid)
        message(CONTENT) {
            string(MESSAGE, "c$mid")
            pictures.forEach { message(PICTURES, it) }
        }
        if (translated != null) message(TRANSLATED_CONTENT) { message(PICTURES, translated) }
        subs.forEach { message(SUB_REPLIES, it) }
    }

    private fun pictures(comment: ProtoMessage, content: Int = CONTENT) = comment.message(content)!!.messages(PICTURES)

    private fun assertPlaysWithoutIcon(picture: ProtoMessage) {
        assertEquals(true, picture.bool(PLAY_GIF))
        assertFalse(picture.has(TOP_RIGHT_ICON))
    }

    private fun allPictures(reply: ProtoMessage): List<ProtoMessage> {
        val comments = intArrayOf(MAIN_REPLIES, UP_TOP, 5, 6, TOP_REPLIES).flatMap { reply.messages(it) }
        return (comments + comments.flatMap { it.messages(SUB_REPLIES) }).flatMap { c -> c.message(CONTENT)?.messages(PICTURES).orEmpty() }
    }

    @Test
    fun isOffByDefaultInTheCommentsCategoryAndRoutesTheThreeCommentLists() {
        assertSame(commentGif, Features.byKey(Features.COMMENT_GIF))
        assertFalse(commentGif.defaultOn)
        assertEquals(Category.COMMENTS, commentGif.category)
        assertEquals(
            listOf("$SERVICE/MainList", "$SERVICE/DetailList", "$SERVICE/DialogList"),
            commentGif.rules.map { it.route },
        )
    }

    @Test
    fun theCapturedListLosesEveryVipBadgeAndPlaysEveryPicture() {
        val before = ProtoMessage.parse(listFixture("$SERVICE/MainList", "ad-video"))
        assertTrue(allPictures(before).any { it.string(TOP_RIGHT_ICON) == VIP_BADGE })
        assertTrue(allPictures(before).any { it.bool(PLAY_GIF) != true })

        val after = ProtoMessage.parse(edit("MainList")(listFixture("$SERVICE/MainList", "ad-video")))
        val pictures = allPictures(after)
        assertEquals(allPictures(before).size, pictures.size)
        assertEquals(allPictures(before).map { it.string(IMG_SRC) }, pictures.map { it.string(IMG_SRC) })
        pictures.forEach(::assertPlaysWithoutIcon)
    }

    @Test
    fun rootsPinnedCommentsAndTheirSubRepliesAllPlay() {
        val reply = proto {
            message(MAIN_REPLIES, comment(1, picture("a.gif", icon = VIP_BADGE), subs = listOf(comment(2, picture("b.gif")))))
            message(UP_TOP, comment(3, picture("c.gif")))
            message(TOP_REPLIES, comment(4, picture("d.gif")))
        }
        val after = ProtoMessage.parse(edit("MainList")(reply))
        val pictures = allPictures(after)
        assertEquals(listOf("a.gif", "b.gif", "c.gif", "d.gif"), pictures.mapNotNull { it.string(IMG_SRC) }.sorted())
        pictures.forEach(::assertPlaysWithoutIcon)
    }

    @Test
    fun theLongPictureBadgeStays() {
        val reply = proto { message(MAIN_REPLIES, comment(1, picture("long.jpg", badge = "长图"))) }
        val picture = pictures(ProtoMessage.parse(edit("MainList")(reply)).message(MAIN_REPLIES)!!).single()
        assertEquals("长图", picture.message(PICTURE_BADGE)!!.string(2))
        assertPlaysWithoutIcon(picture)
    }

    @Test
    fun aTranslatedContentsPicturesPlayToo() {
        val reply = proto { message(MAIN_REPLIES, comment(1, translated = picture("t.gif", icon = VIP_BADGE))) }
        val root = ProtoMessage.parse(edit("MainList")(reply)).message(MAIN_REPLIES)!!
        assertPlaysWithoutIcon(pictures(root, TRANSLATED_CONTENT).single())
    }

    @Test
    fun theDetailRootAndItsRepliesPlay() {
        val reply = proto { message(DETAIL_ROOT, comment(1, picture("a.gif"), subs = listOf(comment(2, picture("b.gif", icon = VIP_BADGE))))) }
        val root = ProtoMessage.parse(edit("DetailList")(reply)).message(DETAIL_ROOT)!!
        assertPlaysWithoutIcon(pictures(root).single())
        assertPlaysWithoutIcon(pictures(root.messages(SUB_REPLIES).single()).single())
    }

    @Test
    fun everyDialogReplyPlays() {
        val reply = proto {
            message(DIALOG_REPLIES, comment(1, picture("a.gif", icon = VIP_BADGE)))
            message(DIALOG_REPLIES, comment(2, picture("b.gif")))
        }
        ProtoMessage.parse(edit("DialogList")(reply)).messages(DIALOG_REPLIES).forEach { assertPlaysWithoutIcon(pictures(it).single()) }
    }

    @Test
    fun aListWhosePicturesAlreadyPlayWithoutIconsComesBackAsTheSameArray() {
        val reply = proto { message(MAIN_REPLIES, comment(1, picture("a.gif", playGif = true))) }
        assertSame(reply, edit("MainList")(reply))
    }

    @Test
    fun commentsWithoutPicturesComeBackAsTheSameArray() {
        val plainNoPics = proto { message(MAIN_REPLIES, comment(1)) }
        assertSame(plainNoPics, edit("MainList")(plainNoPics))
        val empty = ByteArray(0)
        assertArrayEquals(empty, edit("DetailList")(empty))
        assertNull(ProtoMessage.parse(edit("DialogList")(empty)).message(DIALOG_REPLIES))
    }
}
