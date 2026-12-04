package io.github.bilipure.core

private fun asSwitch(row: ProtoMessage) {
    row.setVarint(Playerunite.SettingItem.STYLE, Playerunite.SettingItemStyle.SWITCH)
    row.remove(Playerunite.SettingItem.MORE)
}

internal val backgroundPlay = Feature(
    key = Features.BACKGROUND_PLAY,
    title = "解锁后台听视频",
    summary = "版权受限的视频也能在「更多」面板打开后台听视频，退到后台或锁屏后继续播放声音；小窗和投屏仍受版权限制。",
    category = Category.MISC,
    defaultOn = true,
    rules = listOf(
        Rule.Moss("${Playerunite.SERVICE}/PlayViewUnite", edit = supportArcConf(Playerunite.ConfType.BACKGROUNDPLAY)),
        Rule.Moss("${Playerunite.SERVICE}/PlayHalfChannels", edit = unlockSetting(Playerunite.SettingType.BACKGROUND_PLAY, ::asSwitch)),
    ),
)
