package io.github.bilienhancer.core

internal val smallWindow = Feature(
    key = Features.SMALL_WINDOW,
    title = "解锁小窗播放",
    summary = "解除版权视频的小窗播放限制，投屏仍受限。",
    category = Category.PLAYER,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("${Playerunite.SERVICE}/PlayViewUnite", edit = supportArcConf(Playerunite.ConfType.SMALLWINDOW)),
        Rule.Moss("${Playerunite.SERVICE}/PlayHalfChannels", edit = unlockSetting(Playerunite.SettingType.SMALL_WINDOW)),
    ),
)
