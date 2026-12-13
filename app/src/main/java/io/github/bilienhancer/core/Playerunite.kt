package io.github.bilienhancer.core

internal object Playerunite {
    const val SERVICE = "bilibili.app.playerunite.v1.Player"
    const val PLAYURL_SERVICE = "bilibili.app.playurl.v1.PlayURL"

    object PlayViewUniteReq {
        const val VOD = 1
        const val SPMID = 2
        const val FROM_SPMID = 3
        const val EXTRA_CONTENT = 4
        const val FROM_SCENE = 8
    }

    object VideoVod {
        const val QN = 3
        const val FNVAL = 5
        const val DOWNLOAD = 6
        const val FOURK = 8
        const val IS_NEED_TRIAL = 11
    }

    object LegacyPlayViewReq {
        const val SPMID = 9
        const val FROM_SPMID = 10
    }

    object PlayViewUniteReply {
        const val VOD_INFO = 1
        const val PLAY_ARC_CONF = 2
        const val PLAY_ARC = 6
        const val QN_TRIAL_INFO = 7
    }

    object PlayArc {
        const val AID = 2
        const val CID = 3
        const val DURATION = 8
        const val DURATION_MS = 11
    }

    object VodInfo {
        const val QUALITY = 1
        const val FORMAT = 2
        const val TIMELENGTH = 3
        const val VIDEO_CODECID = 4
        const val STREAM_LIST = 5
        const val DASH_AUDIO = 6
        const val DOLBY = 7
        const val LOSS_LESS_ITEM = 9
        const val QN_PANEL = 12
    }

    object QnPanel {
        const val ITEMS = 1
        const val STREAM_INFO = 1
        const val GROUP = 2
    }

    object QnGroup {
        const val NEED_VIP = 1
        const val VIP_FREE = 3
        const val STREAM_INFOS = 6
    }

    object Stream {
        const val STREAM_INFO = 1
        const val DASH_VIDEO = 2
        const val MULTI_DASH_VIDEO = 4
    }

    object MultiDashVideo {
        const val DASH_VIDEOS = 1
    }

    object StreamInfo {
        const val QUALITY = 1
        const val FORMAT = 2
        const val DESCRIPTION = 3
        const val ERR_CODE = 4
        const val NEED_VIP = 6
        const val NEED_LOGIN = 7
        const val NEW_DESCRIPTION = 11
        const val DISPLAY_DESC = 12
        const val VIP_FREE = 14
    }

    object DashVideo {
        const val BASE_URL = 1
        const val BACKUP_URL = 2
        const val BANDWIDTH = 3
        const val CODECID = 4
        const val SIZE = 6
        const val AUDIO_ID = 7
        const val FRAME_RATE = 9
        const val WIDTH = 10
        const val HEIGHT = 11
    }

    object DashItem {
        const val ID = 1
        const val BASE_URL = 2
        const val BACKUP_URL = 3
        const val BANDWIDTH = 4
        const val CODECID = 5
        const val SIZE = 7
        const val FRAME_RATE = 8
    }

    object DolbyItem {
        const val AUDIO = 2
    }

    object LossLessItem {
        const val AUDIO = 2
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
