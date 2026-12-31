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

    object ExtraContentEntry {
        const val KEY = 1
        const val VALUE = 2
    }

    object VideoVod {
        const val AID = 1
        const val CID = 2
        const val QN = 3
        const val FNVAL = 5
        const val DOWNLOAD = 6
        const val FOURK = 8
        const val PREFER_CODEC_TYPE = 9
        const val IS_NEED_TRIAL = 11
    }

    object LegacyPlayViewReq {
        const val SPMID = 9
        const val FROM_SPMID = 10
    }

    object PlayViewUniteReply {
        const val VOD_INFO = 1
        const val PLAY_ARC_CONF = 2
        const val SUPPLEMENT = 5
        const val PLAY_ARC = 6
        const val QN_TRIAL_INFO = 7
        const val VIEW_INFO = 9
    }

    /** `google.protobuf.Any`. */
    object AnyMessage {
        const val TYPE_URL = 1
        const val VALUE = 2
    }

    /** `playershared.ViewInfo`. */
    object ViewInfo {
        const val DIALOG_MAP = 1
    }

    object DialogMapEntry {
        const val KEY = 1
        const val VALUE = 2
    }

    /** `playershared.Dialog`. */
    object Dialog {
        const val STYLE_TYPE = 1
        const val BACKGROUND_INFO = 2
        const val TITLE = 3
        const val SUBTITLE = 4
    }

    object GuideStyle {
        const val SIMPLE_TEXT = 3L
    }

    object BackgroundInfo {
        const val DRAWABLE_COLOR = 1
    }

    object TextInfo {
        const val TEXT = 1
        const val TEXT_COLOR = 2
    }

    /** `pgcanymodel.PGCAnyModel`. */
    object PgcAny {
        const val BUSINESS = 3
        const val VIEW_INFO = 5
    }

    object PgcBusiness {
        const val EP_WHOLE_DURATION = 8
        const val EPISODE_INFO = 18
    }

    object PgcEpisode {
        const val EP_ID = 1
        const val CID = 2
        const val AID = 3
        const val EP_STATUS = 4
        const val SEASON_INFO = 5
    }

    object PgcSeason {
        const val SEASON_ID = 1
        const val SEASON_TYPE = 2
        const val TITLE = 5
    }

    object PgcViewInfo {
        const val DIALOG = 1
        const val END_PAGE = 5
        const val EXT_DIALOG = 11
    }

    object PgcEndPage {
        const val DIALOG = 1
    }

    object PgcDialog {
        const val MSG = 2
        const val TYPE = 3
        const val TITLE = 6
        const val SUBTITLE = 7
    }

    object PlayArc {
        const val VIDEO_TYPE = 1
        const val AID = 2
        const val CID = 3
        const val DIMENSION = 7
        const val DURATION = 8
        const val IS_PREVIEW = 9
        const val WATCH_TIME_LENGTH = 10
        const val DURATION_MS = 11
    }

    object BizType {
        const val PGC = 2L
    }

    object Dimension {
        const val WIDTH = 1
        const val HEIGHT = 2
        const val ROTATE = 3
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
        const val INTACT = 8
        const val NO_REXCODE = 9
        const val ATTRIBUTE = 10
        const val NEW_DESCRIPTION = 11
        const val DISPLAY_DESC = 12
        const val SUPERSCRIPT = 13
        const val VIP_FREE = 14
    }

    object DashVideo {
        const val BASE_URL = 1
        const val BACKUP_URL = 2
        const val BANDWIDTH = 3
        const val CODECID = 4
        const val MD5 = 5
        const val SIZE = 6
        const val AUDIO_ID = 7
        const val NO_REXCODE = 8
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
        const val MD5 = 6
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
        const val FLIPCONF = 1L
        const val CASTCONF = 2L
        const val SUBTITLE = 4L
        const val PLAYBACKRATE = 5L
        const val TIMEUP = 6L
        const val PLAYBACKMODE = 7L
        const val SCALEMODE = 8L
        const val BACKGROUNDPLAY = 9L
        const val SCREENSHOT = 15L
        const val LOCKSCREEN = 16L
        const val PLAYBACKSPEED = 18L
        const val DEFINITION = 19L
        const val SELECTIONS = 20L
        const val NEXT = 21L
        const val EDITDM = 22L
        const val SMALLWINDOW = 23L
        const val OUTERDM = 25L
        const val INNERDM = 26L
        const val RECORDSCREEN = 34L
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

/** Marks a StreamInfo as available once its quality has a usable video URL. */
internal fun ProtoMessage.markStreamAvailable() {
    if (bool(Playerunite.StreamInfo.NEED_VIP) != true) return
    remove(Playerunite.StreamInfo.NEED_VIP)
    setVarint(Playerunite.StreamInfo.VIP_FREE, 1)
}

/** The `play_arc_conf` entry for [type] that the client reads as playable and not disabled. */
internal fun supportedConf(type: Long): ByteArray = ProtoMessage.build { entry ->
    entry.setVarint(Playerunite.ArcConfsEntry.KEY, type)
    entry.addMessage(Playerunite.ArcConfsEntry.VALUE, ProtoMessage.build { it.setVarint(Playerunite.ArcConf.IS_SUPPORT, 1) })
}

/** The `PlayViewUnite` edit that leaves each of [types] in `play_arc_conf` as its [supportedConf]. */
internal fun supportArcConf(vararg types: Long): (ByteArray) -> ByteArray {
    val typeSet = types.toSet()
    val supported = typeSet.map(::supportedConf)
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
