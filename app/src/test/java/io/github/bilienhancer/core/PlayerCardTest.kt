package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test

private const val CHRONOS = 2
private const val ARC_SHOT = 3
private const val FRAGMENT_RES = 5
private const val VIDEO_POINT = 2
private const val CONTRACT_CARD = 3
private const val COMMAND_DMS = 1

class PlayerCardTest : ViewuniteTest() {
    private val progress = edit(playerCard, "ViewProgress")

    private val fixtureNames = listOf("ad-video.bin", "plain.bin")

    private fun real(name: String) = ProtoMessage.parse(fixture(progressFixtures, name))

    private val material = proto { varint(4, 6); string(2, "活动") }
    private val point = proto { string(4, "chapter") }
    private val contract = proto { varint(1, 3) }
    private val command = proto { string(2, "#ATTENTION#") }
    private val card = proto { varint(1, 77); varint(5, 1) }
    private val attention = proto { varint(1, 12) }

    private fun fullReply(): ByteArray {
        val real = real("ad-video.bin")
        return proto {
            message(Viewunite.ViewProgressReply.VIDEO_GUIDE) {
                message(Viewunite.VideoGuide.MATERIAL, material)
                message(Viewunite.VideoGuide.MATERIAL, material)
                message(VIDEO_POINT, point)
                message(CONTRACT_CARD, contract)
                message(Viewunite.VideoGuide.RIGHT_MATERIAL, material)
            }
            message(CHRONOS, real.message(CHRONOS)!!.toByteArray())
            message(ARC_SHOT, real.message(ARC_SHOT)!!.toByteArray())
            message(Viewunite.ViewProgressReply.DM) {
                message(COMMAND_DMS, command)
                message(Viewunite.DmResource.ATTENTION, attention)
                message(Viewunite.DmResource.CARDS, card)
                message(Viewunite.DmResource.CARDS, card)
                message(COMMAND_DMS, command)
            }
            message(FRAGMENT_RES, proto { varint(1, 1) })
        }
    }

    @Test
    fun theDeviceRepliesCarriedNoCardsSoTheRealOnesComeBackAsTheSameArray() {
        for (name in fixtureNames) {
            val bytes = fixture(progressFixtures, name)
            assertSame(name, bytes, progress(bytes))
        }
    }

    @Test
    fun theCardsTheFollowGuideAndBothMaterialsGoAndEverythingElseStaysByteForByte() {
        val before = fullReply()

        val result = ProtoMessage.parse(progress(before))

        val original = ProtoMessage.parse(before)
        val videoGuide = result.message(Viewunite.ViewProgressReply.VIDEO_GUIDE)!!
        assertFalse(videoGuide.has(Viewunite.VideoGuide.MATERIAL))
        assertFalse(videoGuide.has(Viewunite.VideoGuide.RIGHT_MATERIAL))
        assertArrayEquals(point, videoGuide.message(VIDEO_POINT)!!.toByteArray())
        assertArrayEquals(contract, videoGuide.message(CONTRACT_CARD)!!.toByteArray())
        val dm = result.message(Viewunite.ViewProgressReply.DM)!!
        assertFalse(dm.has(Viewunite.DmResource.CARDS))
        assertFalse(dm.has(Viewunite.DmResource.ATTENTION))
        assertEquals(2, dm.messages(COMMAND_DMS).size)
        dm.messages(COMMAND_DMS).forEach { assertArrayEquals(command, it.toByteArray()) }
        for (field in listOf(CHRONOS, ARC_SHOT, FRAGMENT_RES)) {
            assertArrayEquals("field $field", original.message(field)!!.toByteArray(), result.message(field)!!.toByteArray())
        }
    }
}
