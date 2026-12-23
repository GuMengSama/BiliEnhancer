package io.github.bilienhancer.core

import io.github.bilienhancer.core.Playerunite.ConfType
import io.github.bilienhancer.core.Playerunite.SettingType
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val PLAY = "bilibili.app.playerunite.v1.Player/PlayViewUnite"
private const val PANEL = "bilibili.app.playerunite.v1.Player/PlayHalfChannels"
private const val SUBTITLE = 4L
private const val CID = 120453316L

class RegionLimitsTest : RegionTest() {
    private val restricted = fixture(playViewDir, "area-limit.bin")
    private val copyright = fixture(playViewDir, "copyright.bin")
    private val lifted = setOf(ConfType.CASTCONF, SUBTITLE, ConfType.BACKGROUNDPLAY, ConfType.SMALLWINDOW)

    private fun play(reply: ByteArray, answer: RegionReply = RegionReply.Ok(JSONObject(resourceText("region/playurl.json")))): ByteArray {
        serve(Region.HK to answer)
        val request = proto { message(1) { varint(2, CID); varint(3, 80) } }
        return router(Region.HK).prepareMoss(PLAY, request)!!.reply(reply)
    }

    private fun confs(reply: ByteArray): Map<Long?, List<Byte>> =
        arcConfs(reply).associate { key(it) to it.message(Playerunite.ArcConfsEntry.VALUE)!!.toByteArray().toList() }

    private fun closable(reply: ByteArray) = ProtoMessage.parse(reply).message(5)!!.message(2)!!.message(6)?.varint(1)

    private fun panel(reply: ByteArray): ByteArray {
        RegionUnlock.remember(CID, Unlocked(Region.HK, 285145, 28669))
        return router(Region.HK).prepareMoss(PANEL, proto { varint(1, 69497122); varint(2, CID) })!!.reply(reply)
    }

    /** The restricted episode with the limits of a video whose copyright owner forbids casting, background play and small window. */
    private fun withCopyrightLimits() = ProtoMessage.edit(restricted) {
        it.remove(2)
        it.addMessage(2, ProtoMessage.parse(copyright).message(2)!!.toByteArray())
    }

    @Test
    fun anUnlockedEpisodeCanShowAndHideSubtitles() {
        assertFalse(arcConf(restricted, SUBTITLE).has(Playerunite.ArcConf.IS_SUPPORT))
        assertNull(closable(restricted))

        val edited = play(restricted)

        assertArrayEquals(supported(), arcConf(edited, SUBTITLE).toByteArray())
        assertEquals(1L, closable(edited))
    }

    @Test
    fun copyrightLimitsAreLiftedAndEveryOtherEntryStays() {
        val limited = withCopyrightLimits()
        val edited = play(limited)

        for (type in lifted) assertArrayEquals("$type", supported(), arcConf(edited, type).toByteArray())
        assertEquals(confs(limited) - lifted, confs(edited) - lifted)
    }

    @Test
    fun anEpisodeNoServerPlaysKeepsItsLimits() {
        val limited = withCopyrightLimits()
        assertEquals(confs(limited), confs(play(limited, RegionReply.Refused("HTTP 412"))))
    }

    @Test
    fun theEmptyPanelOfAnUnlockedEpisodeGetsTheUsualRows() {
        val edited = panel(ByteArray(0))
        val plain = fixture(halfChannelsDir, "plain.bin")

        assertEquals(listOf(4L, 22L, 1L, 6L, 7L, 8L, 9L, 10L, 11L, 30L, 12L, 13L), rows(edited).map(::type))
        for (row in rows(edited)) assertArrayEquals(row(plain, type(row)!!).toByteArray(), row.toByteArray())
        assertEquals(listOf(1L, null), ProtoMessage.parse(edited).messages(1).map { it.varint(3) })
    }

    @Test
    fun rowsBilibiliSendsLoseTheirCopyrightControl() {
        val limited = fixture(halfChannelsDir, "copyright.bin")
        val edited = panel(limited)

        for (type in listOf(SettingType.CAST, SettingType.SMALL_WINDOW, SettingType.BACKGROUND_PLAY)) {
            assertTrue(hasControl(row(limited, type)))
            assertFalse(hasControl(row(edited, type)))
        }
        assertEquals(rows(limited).map(::type), rows(edited).map(::type))
        assertEquals(Playerunite.SettingItemStyle.SWITCH, row(edited, SettingType.BACKGROUND_PLAY).varint(Playerunite.SettingItem.STYLE))
    }

    @Test
    fun thePanelOfAnyOtherVideoIsNotTouched() {
        val limited = fixture(halfChannelsDir, "copyright.bin")
        val call = router(Region.HK).prepareMoss(PANEL, proto { varint(1, 69497122); varint(2, CID) })!!

        assertSame(limited, call.reply(limited))
    }
}
