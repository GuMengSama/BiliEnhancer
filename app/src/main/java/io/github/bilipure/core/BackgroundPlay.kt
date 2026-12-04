package io.github.bilipure.core

internal object Playerunite {
    const val SERVICE = "bilibili.app.playerunite.v1.Player"

    object PlayViewUniteReply {
        const val PLAY_ARC_CONF = 2
    }

    object PlayArcConf {
        const val ARC_CONFS = 1
    }

    object ArcConfsEntry {
        const val KEY = 1
        const val VALUE = 2
    }

    object ArcConf {
        const val IS_SUPPORT = 1
    }

    object ConfType {
        const val BACKGROUNDPLAY = 9L
    }

    object PlayHalfChannelsReply {
        const val GROUPS = 1
    }

    object SettingGroup {
        const val ITEMS = 2
    }

    object SettingItem {
        const val BASE = 1
        const val STYLE = 2
        const val MORE = 3
    }

    object SettingBase {
        const val TYPE = 3
        const val CONTROL = 4
    }

    object SettingType {
        const val BACKGROUND_PLAY = 9L
    }

    object SettingItemStyle {
        const val SWITCH = 1L
    }
}

private val supportedBackgroundPlay: ByteArray = ProtoMessage.build { entry ->
    entry.setVarint(Playerunite.ArcConfsEntry.KEY, Playerunite.ConfType.BACKGROUNDPLAY)
    entry.addMessage(Playerunite.ArcConfsEntry.VALUE, ProtoMessage.build { it.setVarint(Playerunite.ArcConf.IS_SUPPORT, 1) })
}

private fun editPlayView(reply: ProtoMessage) {
    reply.message(Playerunite.PlayViewUniteReply.PLAY_ARC_CONF)?.let { conf ->
        conf.removeIf(Playerunite.PlayArcConf.ARC_CONFS) { it.varint(Playerunite.ArcConfsEntry.KEY) == Playerunite.ConfType.BACKGROUNDPLAY }
        conf.addMessage(Playerunite.PlayArcConf.ARC_CONFS, supportedBackgroundPlay)
    }
}

private fun editHalfChannels(reply: ProtoMessage) {
    for (group in reply.messages(Playerunite.PlayHalfChannelsReply.GROUPS)) {
        for (item in group.messages(Playerunite.SettingGroup.ITEMS)) {
            val base = item.message(Playerunite.SettingItem.BASE) ?: continue
            if (base.varint(Playerunite.SettingBase.TYPE) != Playerunite.SettingType.BACKGROUND_PLAY) continue
            base.remove(Playerunite.SettingBase.CONTROL)
            item.setVarint(Playerunite.SettingItem.STYLE, Playerunite.SettingItemStyle.SWITCH)
            item.remove(Playerunite.SettingItem.MORE)
        }
    }
}

internal val backgroundPlay = Feature(
    key = Features.BACKGROUND_PLAY,
    title = "解锁后台听视频",
    summary = "版权受限的视频也能在「更多」面板打开后台听视频，退到后台或锁屏后继续播放声音；小窗和投屏仍受版权限制。",
    category = Category.MISC,
    defaultOn = true,
    rules = listOf(
        Rule.Moss("${Playerunite.SERVICE}/PlayViewUnite") { ProtoMessage.edit(it, ::editPlayView) },
        Rule.Moss("${Playerunite.SERVICE}/PlayHalfChannels") { ProtoMessage.edit(it, ::editHalfChannels) },
    ),
)
