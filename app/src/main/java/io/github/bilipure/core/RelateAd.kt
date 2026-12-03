package io.github.bilipure.core

private const val OPERATION = "operation"

private fun isAd(card: ProtoMessage): Boolean = when (card.varint(Viewunite.RelateCard.RELATE_CARD_TYPE)) {
    Viewunite.RelateCardType.GAME,
    Viewunite.RelateCardType.CM,
    Viewunite.RelateCardType.LIVE,
    Viewunite.RelateCardType.MINI_PROGRAM,
    -> true
    // The host itself does not count an AV card placed by operation as an organic recommendation.
    Viewunite.RelateCardType.AV -> card.message(Viewunite.RelateCard.BASIC_INFO)?.string(Viewunite.CardBasicInfo.FROM) == OPERATION
    else -> false
}

/** Drops the entries of [owner]'s repeated [field] whose relate card ([relateOf] of the entry) is an ad, and clears `cm_stock` on the rest. */
private fun filterCards(owner: ProtoMessage, field: Int, relateOf: (ProtoMessage) -> ProtoMessage? = { it }) {
    owner.removeIf(field) { entry -> relateOf(entry)?.let(::isAd) == true }
    owner.messages(field).forEach { entry -> relateOf(entry)?.remove(Viewunite.RelateCard.CM_STOCK) }
}

private fun filterRelates(module: ProtoMessage) {
    module.message(Viewunite.Module.RELATES)?.let { filterCards(it, Viewunite.Relates.CARDS) }
}

private fun editView(reply: ProtoMessage) {
    introductionTabs(reply).flatMap { it.messages(Viewunite.IntroductionTab.MODULES) }.forEach(::filterRelates)
}

private fun editFeed(reply: ProtoMessage) = filterCards(reply, Viewunite.RelatesFeedReply.RELATES)

// The entries are cards the server inserts into the end page's own list, each at its card_index.
private fun editEndPage(reply: ProtoMessage) {
    filterCards(reply, Viewunite.ViewEndPageReply.RELATES) { it.message(Viewunite.ViewEndPageCard.RELATE) }
    reply.remove(Viewunite.ViewEndPageReply.HALF)
}

private fun editAsync(reply: ProtoMessage) {
    reply.remove(Viewunite.AIRelateAsyncReply.CM)
    reply.message(Viewunite.AIRelateAsyncReply.MODULE)?.messages(Viewunite.AsyncModule.MODULES)?.forEach(::filterRelates)
}

internal val relateAd = Feature(
    key = Features.RELATE_AD,
    title = "屏蔽相关推荐广告",
    summary = "移除相关推荐、加载更多和播放结束页里的游戏、广告、直播、小程序和运营位视频卡片，并清掉结束页的半屏广告，普通视频推荐照常显示。",
    category = Category.AD,
    defaultOn = true,
    rules = listOf(
        Rule.Moss("${Viewunite.SERVICE}/View") { ProtoMessage.edit(it, ::editView) },
        Rule.Moss("${Viewunite.SERVICE}/RelatesFeed") { ProtoMessage.edit(it, ::editFeed) },
        Rule.Moss("${Viewunite.SERVICE}/ViewEndPage") { ProtoMessage.edit(it, ::editEndPage) },
        Rule.Moss("${Viewunite.SERVICE}/AIRelateAsync") { ProtoMessage.edit(it, ::editAsync) },
    ),
)
