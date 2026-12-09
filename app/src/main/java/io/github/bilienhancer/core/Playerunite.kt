package io.github.bilienhancer.core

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
        const val CASTCONF = 2L
        const val BACKGROUNDPLAY = 9L
        const val SMALLWINDOW = 23L
        const val LISTEN = 36L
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
        const val SMALL_WINDOW = 4L
        const val CAST = 22L
    }

    object SettingItemStyle {
        const val SWITCH = 1L
    }
}

/** The `PlayViewUnite` edit that leaves each of [types] in `play_arc_conf` as a bare `is_support`, which the client reads as playable and not disabled. */
internal fun supportArcConf(vararg types: Long): (ByteArray) -> ByteArray {
    val typeSet = types.toSet()
    val supportedValue = ProtoMessage.build { it.setVarint(Playerunite.ArcConf.IS_SUPPORT, 1) }
    val supported = typeSet.map { type ->
        ProtoMessage.build { entry ->
            entry.setVarint(Playerunite.ArcConfsEntry.KEY, type)
            entry.addMessage(Playerunite.ArcConfsEntry.VALUE, supportedValue)
        }
    }
    return { bytes ->
        ProtoMessage.edit(bytes) { reply ->
            reply.message(Playerunite.PlayViewUniteReply.PLAY_ARC_CONF)?.let { conf ->
                conf.removeIf(Playerunite.PlayArcConf.ARC_CONFS) { it.varint(Playerunite.ArcConfsEntry.KEY) in typeSet }
                for (entry in supported) {
                    conf.addMessage(Playerunite.PlayArcConf.ARC_CONFS, entry)
                }
            }
        }
    }
}

/** The `PlayHalfChannels` edit that drops the copyright `control` from each row of setting [type], then runs [fix] on that row. */
internal fun unlockSetting(type: Long, fix: (ProtoMessage) -> Unit = {}): (ByteArray) -> ByteArray = { bytes ->
    ProtoMessage.edit(bytes) { reply ->
        for (group in reply.messages(Playerunite.PlayHalfChannelsReply.GROUPS)) {
            for (item in group.messages(Playerunite.SettingGroup.ITEMS)) {
                val base = item.message(Playerunite.SettingItem.BASE) ?: continue
                if (base.varint(Playerunite.SettingBase.TYPE) != type) continue
                base.remove(Playerunite.SettingBase.CONTROL)
                fix(item)
            }
        }
    }
}
