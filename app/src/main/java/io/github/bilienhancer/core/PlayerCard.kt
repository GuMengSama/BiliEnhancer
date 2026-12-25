package io.github.bilienhancer.core

private fun editProgress(reply: ProtoMessage) {
    reply.message(Viewunite.ViewProgressReply.VIDEO_GUIDE)?.let {
        Blocked.add(it.remove(Viewunite.VideoGuide.MATERIAL) + it.remove(Viewunite.VideoGuide.RIGHT_MATERIAL))
    }
    reply.message(Viewunite.ViewProgressReply.DM)?.let {
        Blocked.add(it.remove(Viewunite.DmResource.CARDS) + it.remove(Viewunite.DmResource.ATTENTION))
    }
}

internal val playerCard = Feature(
    key = Features.PLAYER_CARD,
    tally = Tally.ITEMS,
    title = "屏蔽播放器运营卡片",
    category = Category.PLAYER,
    topic = Topic.PLAYER_PROMOTION,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("${Viewunite.SERVICE}/ViewProgress") { ProtoMessage.edit(it, ::editProgress) },
    ),
)
