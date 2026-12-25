package io.github.bilienhancer.core

internal val smallWindow = Feature(
    key = Features.SMALL_WINDOW,
    title = "解锁小窗播放",
    category = Category.PLAYER,
    topic = Topic.PLAYER_BACKGROUND,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("${Playerunite.SERVICE}/PlayViewUnite", edit = supportArcConf(Playerunite.ConfType.SMALLWINDOW)),
        Rule.Moss("${Playerunite.SERVICE}/PlayHalfChannels", edit = unlockSetting(Playerunite.SettingType.SMALL_WINDOW)),
    ),
)
