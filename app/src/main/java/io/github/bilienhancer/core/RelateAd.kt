package io.github.bilienhancer.core

private const val OPERATION = "operation"

private fun isAd(card: ProtoMessage): Boolean = when (card.varint(Viewunite.RelateCard.RELATE_CARD_TYPE)) {
    Viewunite.RelateCardType.GAME,
    Viewunite.RelateCardType.CM,
    Viewunite.RelateCardType.LIVE,
    Viewunite.RelateCardType.MINI_PROGRAM,
    Viewunite.RelateCardType.COURSE,
    -> true
    Viewunite.RelateCardType.AV,
    Viewunite.RelateCardType.SPECIAL,
    -> card.message(Viewunite.RelateCard.BASIC_INFO)?.string(Viewunite.CardBasicInfo.FROM) == OPERATION
    // An anime page's resource card. Only shop goods carry mall info.
    Viewunite.RelateCardType.RESOURCE ->
        card.message(Viewunite.RelateCard.RESOURCE)?.has(Viewunite.RelateBangumiResourceCard.MALL_INFO) == true
    else -> false
}

private fun filterCards(owner: ProtoMessage, field: Int, relateOf: (ProtoMessage) -> ProtoMessage? = { it }) {
    Blocked.add(owner.removeIf(field) { entry -> relateOf(entry)?.let(::isAd) == true })
    owner.messages(field).forEach { entry -> Blocked.add(relateOf(entry)?.remove(Viewunite.RelateCard.CM_STOCK) ?: 0) }
}

private fun filterRelates(module: ProtoMessage) {
    module.message(Viewunite.Module.RELATES)?.let { filterCards(it, Viewunite.Relates.CARDS) }
}

private fun editView(reply: ProtoMessage) {
    introductionTabs(reply).flatMap { it.messages(Viewunite.IntroductionTab.MODULES) }.forEach(::filterRelates)
}

private fun editFeed(reply: ProtoMessage) = filterCards(reply, Viewunite.RelatesFeedReply.RELATES)

private fun editEndPage(reply: ProtoMessage) {
    filterCards(reply, Viewunite.ViewEndPageReply.RELATES) { it.message(Viewunite.ViewEndPageCard.RELATE) }
    Blocked.add(reply.remove(Viewunite.ViewEndPageReply.HALF))
}

private fun editAsync(reply: ProtoMessage) {
    Blocked.add(reply.remove(Viewunite.AIRelateAsyncReply.CM))
    reply.message(Viewunite.AIRelateAsyncReply.MODULE)?.messages(Viewunite.AsyncModule.MODULES)?.forEach(::filterRelates)
}

internal val relateAd = Feature(
    key = Features.RELATE_AD,
    tally = Tally.ITEMS,
    title = "屏蔽相关推荐广告",
    category = Category.PLAYER,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("${Viewunite.SERVICE}/View") { ProtoMessage.edit(it, ::editView) },
        Rule.Moss("${Viewunite.SERVICE}/RelatesFeed") { ProtoMessage.edit(it, ::editFeed) },
        Rule.Moss("${Viewunite.SERVICE}/ViewEndPage") { ProtoMessage.edit(it, ::editEndPage) },
        Rule.Moss("${Viewunite.SERVICE}/AIRelateAsync") { ProtoMessage.edit(it, ::editAsync) },
    ),
)
