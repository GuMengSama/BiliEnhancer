package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SERVICE = "bilibili.main.community.reply.v1.Reply"

private const val MAIN_REPLIES = 2
private const val UP_TOP = 4
private const val TOP_REPLIES = 14

private const val SUB_REPLIES = 1
private const val CONTENT = 12
private const val PICTURES = 9

private const val IMG_SRC = 1
private const val TOP_RIGHT_ICON = 5
private const val PLAY_GIF = 6

private const val VIP_BADGE = "https://i0.hdslb.com/bfs/activity-plat/static/20230425/b66bfe4ccfd6bed05bdb54008ff5c7aa/0ufQJIxBvt.png"

class CommentGifTest {
    private fun edit(rpc: String) = commentGif.rules.filterIsInstance<Rule.Moss>().single { it.rpc == "$SERVICE/$rpc" }.edit

    private fun assertPlaysWithoutIcon(picture: ProtoMessage) {
        assertEquals(true, picture.bool(PLAY_GIF))
        assertFalse(picture.has(TOP_RIGHT_ICON))
    }

    private fun allPictures(reply: ProtoMessage): List<ProtoMessage> {
        val comments = intArrayOf(MAIN_REPLIES, UP_TOP, 5, 6, TOP_REPLIES).flatMap { reply.messages(it) }
        return (comments + comments.flatMap { it.messages(SUB_REPLIES) }).flatMap { c -> c.message(CONTENT)?.messages(PICTURES).orEmpty() }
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
    fun foldListUnlocksGifsOnFoldedCommentsAndSubReplies() {
        fun picture(src: String) = proto {
            string(IMG_SRC, src)
            string(TOP_RIGHT_ICON, VIP_BADGE)
            varint(PLAY_GIF, 0)
        }
        val fold = proto {
            message(1) {
                message(CONTENT) { message(PICTURES, picture("https://example.com/root.gif")) }
                message(SUB_REPLIES) {
                    message(CONTENT) { message(PICTURES, picture("https://example.com/sub.gif")) }
                }
            }
        }

        val after = ProtoMessage.parse(edit("FoldList")(fold))
        val root = after.messages(1).single()
        assertPlaysWithoutIcon(root.message(CONTENT)!!.messages(PICTURES).single())
        assertPlaysWithoutIcon(root.messages(SUB_REPLIES).single().message(CONTENT)!!.messages(PICTURES).single())
    }

    @Test
    fun hotspotPageUnlocksGifsOnCommentsAndSubReplies() {
        fun picture(src: String) = proto {
            string(IMG_SRC, src)
            string(TOP_RIGHT_ICON, VIP_BADGE)
            varint(PLAY_GIF, 0)
        }
        val hotspot = proto {
            string(1, "热点标题")
            message(5) {
                message(CONTENT) { message(PICTURES, picture("https://example.com/hotspot.gif")) }
                message(SUB_REPLIES) {
                    message(CONTENT) { message(PICTURES, picture("https://example.com/hotspot-sub.gif")) }
                }
            }
        }

        val after = ProtoMessage.parse(edit("HotspotPage")(hotspot))
        assertEquals("热点标题", after.string(1))
        val root = after.messages(5).single()
        assertPlaysWithoutIcon(root.message(CONTENT)!!.messages(PICTURES).single())
        assertPlaysWithoutIcon(root.messages(SUB_REPLIES).single().message(CONTENT)!!.messages(PICTURES).single())
    }
}
