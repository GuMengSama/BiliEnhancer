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

/** One list of related cards: [field] of [owner]. [relateOf] finds the card in an entry that wraps it. */
internal class RelateCards(
    private val owner: ProtoMessage,
    private val field: Int,
    private val relateOf: (ProtoMessage) -> ProtoMessage? = { it },
) {
    fun drop(unwanted: (ProtoMessage) -> Boolean) = Blocked.add(owner.removeIf(field) { entry -> relateOf(entry)?.let(unwanted) == true })

    fun isEmpty(): Boolean = !owner.has(field)

    fun add(card: ByteArray) = owner.addMessage(field, card)

    fun forEach(action: (ProtoMessage) -> Unit) = owner.messages(field).mapNotNull(relateOf).forEach(action)
}

private fun moduleRelates(module: ProtoMessage): RelateCards? =
    module.message(Viewunite.Module.RELATES)?.let { RelateCards(it, Viewunite.Relates.CARDS) }

internal fun viewRelates(reply: ProtoMessage): List<RelateCards> =
    introductionTabs(reply).flatMap { it.messages(Viewunite.IntroductionTab.MODULES) }.mapNotNull(::moduleRelates)

internal fun feedRelates(reply: ProtoMessage): List<RelateCards> = listOf(RelateCards(reply, Viewunite.RelatesFeedReply.RELATES))

internal fun endPageRelates(reply: ProtoMessage): List<RelateCards> =
    listOf(RelateCards(reply, Viewunite.ViewEndPageReply.RELATES) { it.message(Viewunite.ViewEndPageCard.RELATE) })

internal fun asyncRelates(reply: ProtoMessage): List<RelateCards> =
    reply.message(Viewunite.AIRelateAsyncReply.MODULE)?.messages(Viewunite.AsyncModule.MODULES).orEmpty().mapNotNull(::moduleRelates)

private fun filterCards(cards: RelateCards) {
    cards.drop(::isAd)
    cards.forEach { card ->
        val counted = card.messages(Viewunite.RelateCard.CM_STOCK).any(::hasSourceAd)
        if (card.remove(Viewunite.RelateCard.CM_STOCK) > 0 && counted) Blocked.add(1)
    }
}

private fun editView(reply: ProtoMessage) = viewRelates(reply).forEach(::filterCards)

private fun editFeed(reply: ProtoMessage) = feedRelates(reply).forEach(::filterCards)

private fun editEndPage(reply: ProtoMessage) {
    endPageRelates(reply).forEach(::filterCards)
    Blocked.add(reply.remove(Viewunite.ViewEndPageReply.HALF))
}

private fun editAsync(reply: ProtoMessage) = asyncRelates(reply).forEach(::filterCards)

internal val relateAd = Feature(
    key = Features.RELATE_AD,
    tally = Tally.ITEMS,
    title = "屏蔽相关推荐广告",
    category = Category.PLAYER,
    topic = Topic.PLAYER_RELATE,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("${Viewunite.SERVICE}/View") { ProtoMessage.edit(it, ::editView) },
        Rule.Moss("${Viewunite.SERVICE}/RelatesFeed") { ProtoMessage.edit(it, ::editFeed) },
        Rule.Moss("${Viewunite.SERVICE}/ViewEndPage") { ProtoMessage.edit(it, ::editEndPage) },
        Rule.Moss("${Viewunite.SERVICE}/AIRelateAsync") { ProtoMessage.edit(it, ::editAsync) },
    ),
)
