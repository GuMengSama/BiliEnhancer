package io.github.bilienhancer.core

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
}
