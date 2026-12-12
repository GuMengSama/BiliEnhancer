package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

abstract class PlayeruniteTest {
    protected val playViewDir = "bilibili.app.playerunite.v1.Player_PlayViewUnite"
    protected val halfChannelsDir = "bilibili.app.playerunite.v1.Player_PlayHalfChannels"

    protected fun fixture(dir: String, name: String): ByteArray =
        checkNotNull(RecordingLogger::class.java.classLoader?.getResourceAsStream("moss/$dir/$name")) { "no fixture $dir/$name" }
            .use { it.readBytes() }

    protected fun route(method: String) = "${Playerunite.SERVICE}/$method"

    protected fun edit(feature: Feature, method: String): (ByteArray) -> ByteArray =
        feature.rules.filterIsInstance<Rule.Moss>().single { it.rpc == route(method) }.edit

    protected fun arcConfs(reply: ByteArray): List<ProtoMessage> =
        ProtoMessage.parse(reply).message(Playerunite.PlayViewUniteReply.PLAY_ARC_CONF)!!.messages(Playerunite.PlayArcConf.ARC_CONFS)

    protected fun key(entry: ProtoMessage) = entry.varint(Playerunite.ArcConfsEntry.KEY)

    protected fun arcConf(reply: ByteArray, type: Long): ProtoMessage =
        arcConfs(reply).single { key(it) == type }.message(Playerunite.ArcConfsEntry.VALUE)!!

    protected fun supported() = proto { varint(Playerunite.ArcConf.IS_SUPPORT, 1) }

    protected fun entry(key: Long, conf: ByteArray) = proto {
        varint(Playerunite.ArcConfsEntry.KEY, key)
        message(Playerunite.ArcConfsEntry.VALUE, conf)
    }

    protected fun rows(reply: ByteArray): List<ProtoMessage> =
        ProtoMessage.parse(reply).messages(Playerunite.PlayHalfChannelsReply.GROUPS)
            .flatMap { it.messages(Playerunite.SettingGroup.ITEMS) }

    protected fun type(row: ProtoMessage) = row.message(Playerunite.SettingItem.BASE)?.varint(Playerunite.SettingBase.TYPE)

    protected fun row(reply: ByteArray, type: Long): ProtoMessage = rows(reply).single { type(it) == type }

    protected fun hasControl(row: ProtoMessage) = row.message(Playerunite.SettingItem.BASE)!!.has(Playerunite.SettingBase.CONTROL)

    protected fun assertOnlyUnlocks(feature: Feature, setting: Long, vararg types: Long) {
        val unlockedTypes = types.toSet()
        fun otherConfs(bytes: ByteArray) = arcConfs(bytes).filterNot { key(it) in unlockedTypes }.map { it.toByteArray() }
        fun otherRows(bytes: ByteArray) = rows(bytes).filterNot { type(it) == setting }.map { it.toByteArray() }

        for (name in listOf("copyright.bin", "plain.bin")) {
            val before = fixture(playViewDir, name)
            val after = edit(feature, "PlayViewUnite")(before)
            for (type in types) {
                assertArrayEquals("$name conf $type", supported(), arcConf(after, type).toByteArray())
            }
            assertSameBytes(otherConfs(before), otherConfs(after))
        }

        val before = fixture(halfChannelsDir, "copyright.bin")
        val after = edit(feature, "PlayHalfChannels")(before)
        val original = row(before, setting)
        val unlocked = row(after, setting)
        assertTrue(hasControl(original))
        assertFalse(hasControl(unlocked))
        val base = original.message(Playerunite.SettingItem.BASE)!!
        base.remove(Playerunite.SettingBase.CONTROL)
        assertArrayEquals(base.toByteArray(), unlocked.message(Playerunite.SettingItem.BASE)!!.toByteArray())
        assertSameBytes(otherRows(before), otherRows(after))
    }
}
