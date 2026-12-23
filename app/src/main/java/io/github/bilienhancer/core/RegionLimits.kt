package io.github.bilienhancer.core

import io.github.bilienhancer.core.Playerunite.AnyMessage
import io.github.bilienhancer.core.Playerunite.ConfType
import io.github.bilienhancer.core.Playerunite.PlayHalfChannelsReply
import io.github.bilienhancer.core.Playerunite.PlayViewUniteReply
import io.github.bilienhancer.core.Playerunite.SettingBase
import io.github.bilienhancer.core.Playerunite.SettingGroup
import io.github.bilienhancer.core.Playerunite.SettingItem
import io.github.bilienhancer.core.Playerunite.SettingItemStyle
import io.github.bilienhancer.core.Playerunite.SettingType

private object Limits {
    const val CONF_SUBTITLE = 4L

    const val PGC_PLAY_EXT_CONF = 6
    const val ALLOW_CLOSE_SUBTITLE = 1

    const val HALF_CHANNELS_CID = 2

    const val GROUP_STYLE = 3
    const val GROUP_ICONS = 1L
    const val BASE_ICON = 1
    const val BASE_TITLE = 2
    const val BASE_REPORT = 5
    const val MORE_ICON = 3
    const val STYLE_MORE = 2L
    const val STYLE_SELECT = 3L
    const val STYLE_ICON = 4L
}

/** A row of the player's 更多 panel, as Bilibili sends it for an ordinary video. */
private class PanelRow(val type: Long, val style: Long, val title: String, val reportName: String, val icon: String) {
    fun build(): ByteArray = ProtoMessage.build { row ->
        row.addMessage(
            SettingItem.BASE,
            ProtoMessage.build { base ->
                base.setString(Limits.BASE_ICON, "https://i0.hdslb.com/bfs/$icon")
                base.setString(Limits.BASE_TITLE, title)
                base.setVarint(SettingBase.TYPE, type)
                base.addMessage(Limits.BASE_REPORT, ProtoMessage.build { it.setString(1, "option"); it.setString(2, reportName) })
            },
        )
        row.setVarint(SettingItem.STYLE, style)
        if (style == Limits.STYLE_MORE) {
            row.addMessage(SettingItem.MORE, ProtoMessage.build { it.setString(Limits.MORE_ICON, "arrow-forward-right-line@900") })
        }
    }
}

private const val ICONS = "activity-plat/static/20240422/82ac2611e49c304c91fb79cc76b9b762"
private const val SUBTITLE_ICONS = "activity-plat/static/20251030/467746a96c68611c46194c29089d62f5"

private val ICON_ROWS = listOf(
    PanelRow(SettingType.SMALL_WINDOW, Limits.STYLE_ICON, "小窗播放", "miniPlayer", "$ICONS/wloOyHjlTQ.png"),
    PanelRow(SettingType.CAST, Limits.STYLE_ICON, "投屏", "screencast", "app/4f5e8db7c16b9e334ccaf26618df006e992b4927.png"),
)

private val LIST_ROWS = listOf(
    PanelRow(1, Limits.STYLE_SELECT, "倍速", "speed", "$ICONS/Yyavf8OcsM.png"),
    PanelRow(6, SettingItemStyle.SWITCH, "自动连播", "autoPlayer", "$ICONS/lUncFRtBt9.png"),
    PanelRow(7, Limits.STYLE_SELECT, "循环播放", "circle", "$ICONS/aKJw1xfGDd.png"),
    PanelRow(8, Limits.STYLE_MORE, "定时关闭", "sleepTimer", "$ICONS/OMwp6PPrgB.png"),
    PanelRow(SettingType.BACKGROUND_PLAY, SettingItemStyle.SWITCH, "后台听视频", "background", "$ICONS/o9XPuaKoha.png"),
    PanelRow(10, SettingItemStyle.SWITCH, "字幕", "subtitle", "$SUBTITLE_ICONS/xDVercKMDt.png"),
    PanelRow(11, Limits.STYLE_MORE, "字幕设置", "subtitleSwitch", "$SUBTITLE_ICONS/YDdiXupzzJ.png"),
    PanelRow(30, Limits.STYLE_MORE, "弹幕设置", "dmSetting", "app/56aa0b9b6ce05800108b38fb1c8bb78b29b757ad.png"),
    PanelRow(12, SettingItemStyle.SWITCH, "镜像翻转", "mirror", "$ICONS/arv11nFGr6.png"),
    PanelRow(13, Limits.STYLE_MORE, "更多播放设置", "settingMore", "$ICONS/TzgNkDfqkC.png"),
)

/** Lifts what Bilibili switches off for an episode it does not play here, once a parse server plays it. */
internal object RegionLimits {
    private val support = supportArcConf(ConfType.CASTCONF, Limits.CONF_SUBTITLE, ConfType.BACKGROUNDPLAY, ConfType.SMALLWINDOW)

    private val unlockRows = listOf(
        unlockSetting(SettingType.CAST),
        unlockSetting(SettingType.SMALL_WINDOW),
        unlockSetting(SettingType.BACKGROUND_PLAY) {
            it.setVarint(SettingItem.STYLE, SettingItemStyle.SWITCH)
            it.remove(SettingItem.MORE)
        },
    )

    fun clear(reply: ProtoMessage) {
        val lifted = ProtoMessage.parse(support(reply.toByteArray())).message(PlayViewUniteReply.PLAY_ARC_CONF)
        if (lifted != null) {
            reply.remove(PlayViewUniteReply.PLAY_ARC_CONF)
            reply.addMessage(PlayViewUniteReply.PLAY_ARC_CONF, lifted.toByteArray())
        }
        // Without this the player keeps subtitles on for good.
        val pgc = reply.message(PlayViewUniteReply.SUPPLEMENT)?.message(AnyMessage.VALUE) ?: return
        if (!pgc.has(Limits.PGC_PLAY_EXT_CONF)) pgc.addMessage(Limits.PGC_PLAY_EXT_CONF, ByteArray(0))
        pgc.message(Limits.PGC_PLAY_EXT_CONF)?.setVarint(Limits.ALLOW_CLOSE_SUBTITLE, 1)
    }

    fun prepareHalfChannels(request: ByteArray): Exchange? {
        val cid = ProtoMessage.parse(request).varint(Limits.HALF_CHANNELS_CID) ?: return null
        RegionUnlock.unlocked(cid) ?: return null
        return Exchange(request, edit = ::fillPanel)
    }

    /** Bilibili answers a restricted episode with no rows at all, and the app then shows an empty panel. */
    private fun fillPanel(bytes: ByteArray): ByteArray {
        if (ProtoMessage.parse(bytes).has(PlayHalfChannelsReply.GROUPS)) return unlockRows.fold(bytes) { reply, unlock -> unlock(reply) }
        return ProtoMessage.edit(bytes) { reply ->
            reply.addMessage(PlayHalfChannelsReply.GROUPS, group(ICON_ROWS) { it.setVarint(Limits.GROUP_STYLE, Limits.GROUP_ICONS) })
            reply.addMessage(PlayHalfChannelsReply.GROUPS, group(LIST_ROWS))
        }
    }

    private fun group(rows: List<PanelRow>, style: (ProtoMessage) -> Unit = {}): ByteArray = ProtoMessage.build { group ->
        for (row in rows) group.addMessage(SettingGroup.ITEMS, row.build())
        style(group)
    }
}
