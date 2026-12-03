package io.github.bilipure.core

// Kept: chronos (the script of every interactive overlay), video_guide.video_point (chapters) and dm.command_dms.
private fun editProgress(reply: ProtoMessage) {
    reply.message(Viewunite.ViewProgressReply.VIDEO_GUIDE)?.let {
        it.remove(Viewunite.VideoGuide.MATERIAL)
        it.remove(Viewunite.VideoGuide.RIGHT_MATERIAL)
    }
    reply.message(Viewunite.ViewProgressReply.DM)?.let {
        it.remove(Viewunite.DmResource.CARDS)
        it.remove(Viewunite.DmResource.ATTENTION)
    }
}

internal val playerCard = Feature(
    key = Features.PLAYER_CARD,
    title = "屏蔽播放器运营卡片",
    summary = "清除播放器里定时弹出的运营卡片和关注引导，以及画面上的活动、BGM 和拍同款标签，互动浮层、章节进度和指令弹幕照常显示。",
    category = Category.AD,
    defaultOn = true,
    rules = listOf(
        Rule.Moss("${Viewunite.SERVICE}/ViewProgress") { ProtoMessage.edit(it, ::editProgress) },
    ),
)
