package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test

private const val DISABLED = 2
private const val OTHER_KEY = 3L

class BackgroundPlayTest : PlayeruniteTest() {
    private val playView = edit(backgroundPlay, "PlayViewUnite")
    private val halfChannels = edit(backgroundPlay, "PlayHalfChannels")

    private fun assertBackgroundPlayIsPlainlySupported(reply: ByteArray) {
        for (type in listOf(Playerunite.ConfType.BACKGROUNDPLAY, Playerunite.ConfType.LISTEN)) {
            assertArrayEquals("conf type $type", supported(), arcConf(reply, type).toByteArray())
        }
    }

    @Test
    fun onlyUnlocksBackgroundPlayAndListen() {
        assertOnlyUnlocks(
            backgroundPlay,
            Playerunite.SettingType.BACKGROUND_PLAY,
            Playerunite.ConfType.BACKGROUNDPLAY,
            Playerunite.ConfType.LISTEN,
        )
    }

    @Test
    fun aReplyWithoutPlayArcConfComesBackAsTheSameArray() {
        val empty = ByteArray(0)
        assertSame(empty, playView(empty))
        val other = proto { varint(1, 1); message(3) { varint(1, 1) } }
        assertSame(other, playView(other))
    }

    @Test
    fun aPlayArcConfWithNoBackgroundOrListenEntriesGainsBoth() {
        val keep = entry(OTHER_KEY, proto { varint(Playerunite.ArcConf.IS_SUPPORT, 1) })
        val before = proto {
            varint(1, 5)
            message(Playerunite.PlayViewUniteReply.PLAY_ARC_CONF) { message(Playerunite.PlayArcConf.ARC_CONFS, keep) }
        }

        val after = playView(before)

        assertBackgroundPlayIsPlainlySupported(after)
        assertArrayEquals(keep, arcConfs(after).single { key(it) == OTHER_KEY }.toByteArray())
        assertEquals(5L, ProtoMessage.parse(after).varint(1))

        val emptyConf = proto { message(Playerunite.PlayViewUniteReply.PLAY_ARC_CONF, ByteArray(0)) }
        assertBackgroundPlayIsPlainlySupported(playView(emptyConf))
    }

    @Test
    fun everyBackgroundAndListenEntryIsReplacedNotJustTheFirst() {
        val restricted = proto { varint(DISABLED, 1) }
        val keep = entry(OTHER_KEY, supported())
        val before = proto {
            message(Playerunite.PlayViewUniteReply.PLAY_ARC_CONF) {
                message(Playerunite.PlayArcConf.ARC_CONFS, entry(Playerunite.ConfType.BACKGROUNDPLAY, restricted))
                message(Playerunite.PlayArcConf.ARC_CONFS, entry(Playerunite.ConfType.LISTEN, restricted))
                message(Playerunite.PlayArcConf.ARC_CONFS, keep)
                message(Playerunite.PlayArcConf.ARC_CONFS, entry(Playerunite.ConfType.BACKGROUNDPLAY, restricted))
                message(Playerunite.PlayArcConf.ARC_CONFS, entry(Playerunite.ConfType.LISTEN, restricted))
            }
        }
        val after = playView(before)
        assertBackgroundPlayIsPlainlySupported(after)
        assertArrayEquals(keep, arcConfs(after).single { key(it) == OTHER_KEY }.toByteArray())
    }

    @Test
    fun theNormalHalfChannelsReplyComesBackAsTheSameArray() {
        val plain = fixture(halfChannelsDir, "plain.bin")
        assertSame(plain, halfChannels(plain))
        val empty = ByteArray(0)
        assertSame(empty, halfChannels(empty))
    }

    @Test
    fun aRestrictedRowIsFixedInEveryGroupItAppearsIn() {
        val restricted = proto {
            message(Playerunite.SettingItem.BASE) {
                varint(Playerunite.SettingBase.TYPE, Playerunite.SettingType.BACKGROUND_PLAY)
                message(Playerunite.SettingBase.CONTROL) { varint(1, 1) }
            }
            varint(Playerunite.SettingItem.STYLE, 2)
            message(Playerunite.SettingItem.MORE) { string(2, "版权受限") }
        }
        val reply = proto {
            repeat(2) { message(Playerunite.PlayHalfChannelsReply.GROUPS) { message(Playerunite.SettingGroup.ITEMS, restricted) } }
        }

        val after = halfChannels(reply)

        val fixed = rows(after)
        assertEquals(2, fixed.size)
        for (row in fixed) {
            assertEquals(Playerunite.SettingItemStyle.SWITCH, row.varint(Playerunite.SettingItem.STYLE))
            assertFalse(row.has(Playerunite.SettingItem.MORE))
            assertFalse(row.message(Playerunite.SettingItem.BASE)!!.has(Playerunite.SettingBase.CONTROL))
        }
    }
}
