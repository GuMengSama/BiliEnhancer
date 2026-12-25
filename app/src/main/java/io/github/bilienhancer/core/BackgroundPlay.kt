package io.github.bilienhancer.core

private fun asSwitch(row: ProtoMessage) {
    row.setVarint(Playerunite.SettingItem.STYLE, Playerunite.SettingItemStyle.SWITCH)
    row.remove(Playerunite.SettingItem.MORE)
}

internal val backgroundPlay = Feature(
    key = Features.BACKGROUND_PLAY,
    title = "解锁后台听视频",
    category = Category.PLAYER,
    topic = Topic.PLAYER_BACKGROUND,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("${Playerunite.SERVICE}/PlayViewUnite", edit = supportArcConf(Playerunite.ConfType.BACKGROUNDPLAY, Playerunite.ConfType.LISTEN)),
        Rule.Moss("${Playerunite.SERVICE}/PlayHalfChannels", edit = unlockSetting(Playerunite.SettingType.BACKGROUND_PLAY, ::asSwitch)),
    ),
)
