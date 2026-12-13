package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

private const val OTHER_KEY = 3L

class BackgroundPlayTest : PlayeruniteTest() {
    private val playView = edit(backgroundPlay, "PlayViewUnite")

    private fun assertBackgroundPlayIsPlainlySupported(reply: ByteArray) {
        for (type in listOf(Playerunite.ConfType.BACKGROUNDPLAY, Playerunite.ConfType.LISTEN)) {
            assertArrayEquals("conf type $type", supported(), arcConf(reply, type).toByteArray())
        }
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
}
