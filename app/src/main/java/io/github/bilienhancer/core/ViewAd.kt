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
    Blocked.add(reply.remove(Viewunite.ViewReply.CM))
    introductionTabs(reply).forEach { Blocked.add(it.removeIf(Viewunite.IntroductionTab.MODULES, ::isPromotion)) }
}

// The async relate reply carries goods and video mention modules too, and the host adds them to the introduction.
private fun editAsync(reply: ProtoMessage) {
    Blocked.add(reply.message(Viewunite.AIRelateAsyncReply.MODULE)?.removeIf(Viewunite.AsyncModule.MODULES, ::isPromotion) ?: 0)
}

internal val viewAd = Feature(
    key = Features.VIEW_AD,
    tally = Tally.ITEMS,
    title = "屏蔽视频详情页广告",
    summary = "移除视频页广告、半屏推广、活动横幅与商品橱窗。",
    category = Category.PLAYER,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("${Viewunite.SERVICE}/View") { ProtoMessage.edit(it, ::editView) },
        Rule.Moss("${Viewunite.SERVICE}/AIRelateAsync") { ProtoMessage.edit(it, ::editAsync) },
    ),
)
