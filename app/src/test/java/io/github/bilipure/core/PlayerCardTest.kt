package io.github.bilipure.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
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

    /** Everything a ViewProgress reply carries, the real chronos and video shot of the ad video included. */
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
    fun isOnByDefaultInTheAdCategoryAndRoutesViewProgress() {
        assertSame(playerCard, Features.byKey(Features.PLAYER_CARD))
        assertEquals(Category.AD, playerCard.category)
        assertTrue(playerCard.defaultOn)
        assertEquals(listOf(route("ViewProgress")), playerCard.rules.map { it.route })
    }

    @Test
    fun theDeviceRepliesCarriedNoCardsSoTheRealOnesComeBackAsTheSameArray() {
        for (name in fixtureNames) {
            val bytes = fixture(progressFixtures, name)
            val reply = ProtoMessage.parse(bytes)
            assertTrue(name, reply.has(CHRONOS))
            assertEquals(name, 0, reply.message(Viewunite.ViewProgressReply.VIDEO_GUIDE)!!.toByteArray().size)
            assertEquals(name, 0, reply.message(Viewunite.ViewProgressReply.DM)!!.toByteArray().size)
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
        assertTrue(result.message(CHRONOS)!!.string(2)!!.startsWith("http"))
    }

    @Test
    fun eachClearedFieldGoesOnItsOwn() {
        val cases = mapOf(
            "material" to proto { message(Viewunite.ViewProgressReply.VIDEO_GUIDE) { message(Viewunite.VideoGuide.MATERIAL, material) } },
            "right_material" to proto { message(Viewunite.ViewProgressReply.VIDEO_GUIDE) { message(Viewunite.VideoGuide.RIGHT_MATERIAL, material) } },
            "cards" to proto { message(Viewunite.ViewProgressReply.DM) { message(Viewunite.DmResource.CARDS, card) } },
            "attention" to proto { message(Viewunite.ViewProgressReply.DM) { message(Viewunite.DmResource.ATTENTION, attention) } },
        )
        for ((name, reply) in cases) {
            val result = ProtoMessage.parse(progress(reply))
            val owner = result.message(Viewunite.ViewProgressReply.VIDEO_GUIDE) ?: result.message(Viewunite.ViewProgressReply.DM)!!
            assertEquals(name, 0, owner.toByteArray().size)
        }
    }

    @Test
    fun aReplyWithoutGuideOrDmComesBackAsTheSameArray() {
        val keep = proto {
            message(CHRONOS, real("plain.bin").message(CHRONOS)!!.toByteArray())
            message(Viewunite.ViewProgressReply.VIDEO_GUIDE) {
                message(VIDEO_POINT, point)
                message(CONTRACT_CARD, contract)
            }
            message(Viewunite.ViewProgressReply.DM) { message(COMMAND_DMS, command) }
        }
        assertSame(keep, progress(keep))
        val empty = ByteArray(0)
        assertSame(empty, progress(empty))
        val once = progress(fullReply())
        assertSame(once, progress(once))
    }

    private fun router(enabled: Boolean): Router {
        val config = Config(listOf(playerCard))
        config.reload(flags(Features.PLAYER_CARD to enabled))
        return Router(listOf(playerCard), config, RecordingLogger())
    }

    private fun status(router: Router) = router.featureStatuses(installedPoints()).first { it.key == Features.PLAYER_CARD }.status

    @Test
    fun theRouterEditsAnEnabledFeaturesReplyAndCountsTheHit() {
        val router = router(enabled = true)
        assertTrue(router.mossWanted(route("ViewProgress")))
        val before = fullReply()

        val after = router.applyMoss(route("ViewProgress"), before)

        assertFalse(ProtoMessage.parse(after).message(Viewunite.ViewProgressReply.DM)!!.has(Viewunite.DmResource.CARDS))
        assertEquals(HookStatus.Active(1), status(router))
    }

    @Test
    fun theRouterLeavesTheReplyAloneWhenTheFeatureIsOff() {
        val router = router(enabled = false)
        val before = fullReply()

        assertSame(before, router.applyMoss(route("ViewProgress"), before))
        assertEquals(HookStatus.Off, status(router))
    }
}
