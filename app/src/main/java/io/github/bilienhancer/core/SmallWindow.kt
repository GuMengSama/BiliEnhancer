package io.github.bilienhancer.core

internal val smallWindow = Feature(
    key = Features.SMALL_WINDOW,
    title = "解锁小窗播放",
    summary = "版权受限的视频也能进入小窗播放；投屏仍受版权限制。",
    category = Category.MISC,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("${Playerunite.SERVICE}/PlayViewUnite", edit = supportArcConf(Playerunite.ConfType.SMALLWINDOW)),
        Rule.Moss("${Playerunite.SERVICE}/PlayHalfChannels", edit = unlockSetting(Playerunite.SettingType.SMALL_WINDOW)),
    ),
)
