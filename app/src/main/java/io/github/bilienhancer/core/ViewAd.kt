package io.github.bilienhancer.core

private val PROMOTION = setOf(
    Viewunite.ModuleType.ACTIVITY,
    Viewunite.ModuleType.ACTIVITY_ENTRANCE,
    Viewunite.ModuleType.BANNER,
    Viewunite.ModuleType.ACTIVITY_STAR_RAIL,
    Viewunite.ModuleType.ACTIVITY_IFRAME,
    Viewunite.ModuleType.MERCHANDISE,
    Viewunite.ModuleType.ACTIVITY_GUIDANCE_BAR,
    Viewunite.ModuleType.VIDEO_MENTIONS,
)

private fun isPromotion(module: ProtoMessage) = module.varint(Viewunite.Module.TYPE) in PROMOTION

private fun editView(reply: ProtoMessage) {
    reply.remove(Viewunite.ViewReply.CM)
    introductionTabs(reply).forEach { it.removeIf(Viewunite.IntroductionTab.MODULES, ::isPromotion) }
}

// The async relate reply carries goods and video mention modules too, and the host adds them to the introduction.
private fun editAsync(reply: ProtoMessage) {
    reply.message(Viewunite.AIRelateAsyncReply.MODULE)?.removeIf(Viewunite.AsyncModule.MODULES, ::isPromotion)
}

internal val viewAd = Feature(
    key = Features.VIEW_AD,
    title = "屏蔽视频详情页广告",
    summary = "清掉视频详情页播放器下方、相关推荐位和半屏的广告，移除简介里的活动横幅、视频提及（游戏下载等）和 UP 主商品橱窗，话题标签、搜索词、预约和问卷等其他简介模块照常显示。",
    category = Category.AD,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("${Viewunite.SERVICE}/View") { ProtoMessage.edit(it, ::editView) },
        Rule.Moss("${Viewunite.SERVICE}/AIRelateAsync") { ProtoMessage.edit(it, ::editAsync) },
    ),
)
