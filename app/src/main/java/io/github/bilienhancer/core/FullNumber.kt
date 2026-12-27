package io.github.bilienhancer.core

private const val LOCALIZATION_FORMAT = "kntr.base.localization.g"
private const val LOCALIZATION_RULE = "kntr.base.localization.h"
private const val LEGACY_NUMBER_FORMAT = "com.bilibili.base.util.NumberFormat"
private const val SEARCH_SERVICE = "bilibili.polymer.app.search.v1.Search"
private const val SEARCH_ALL_ITEMS = 4
private const val SEARCH_BY_TYPE_ITEMS = 6
private const val SEARCH_ICON_TYPE_PLAYTIME = 33L

private val ABBREVIATED_NUMBER = Regex("""^\d+(?:\.\d+)?\s*(?:[万亿萬億]|[KkMmBbWw](?![A-Za-z]))\+?""")
private val STAT_INFO_TEXT_FIELDS = intArrayOf(Viewunite.StatInfo.TEXT, Viewunite.StatInfo.PURE_TEXT)
private val RELATE_STAT_CONTAINERS = listOf(
    Viewunite.RelateCard.AV to Viewunite.RelateAvCard.STAT,
    Viewunite.RelateCard.BANGUMI_AV to Viewunite.RelateBangumiAvCard.STAT,
    Viewunite.RelateCard.BANGUMI_UGC to Viewunite.RelateBangumiUgcCard.STAT,
)

private data class SearchCardSpec(
    val cardField: Int,
    val playField: Int,
    val viewContentField: Int,
    val iconTypeField: Int,
)

private val SEARCH_CARD_SPECS = listOf(
    SearchCardSpec(cardField = 37, playField = 8, viewContentField = 24, iconTypeField = 25),
    SearchCardSpec(cardField = 54, playField = 5, viewContentField = 16, iconTypeField = 17),
)

internal fun expandAbbreviated(text: String, exact: Long): String {
    if (exact <= 0L) return text
    val match = ABBREVIATED_NUMBER.find(text) ?: return text
    return exact.toString() + text.substring(match.range.last + 1)
}

private fun rewriteStatInfo(statInfo: ProtoMessage) {
    if (statInfo.string(Viewunite.StatInfo.ICON) == Viewunite.StatInfo.PLAYTIME_ICON) return
    val value = statInfo.varint(Viewunite.StatInfo.VALUE)?.takeIf { it > 0L } ?: return
    for (field in STAT_INFO_TEXT_FIELDS) {
        val raw = statInfo.string(field) ?: continue
        val expanded = expandAbbreviated(raw, value)
        if (expanded != raw) statInfo.setString(field, expanded)
    }
}

private fun rewriteStat(stat: ProtoMessage) {
    stat.message(Viewunite.Stat.VT)?.let(::rewriteStatInfo)
    stat.message(Viewunite.Stat.DANMAKU)?.let(::rewriteStatInfo)
}

private fun rewriteRelateCard(card: ProtoMessage) {
    for ((cardField, statField) in RELATE_STAT_CONTAINERS) {
        card.message(cardField)?.message(statField)?.let(::rewriteStat)
    }
}

private fun editView(reply: ProtoMessage) {
    reply.message(Viewunite.ViewReply.ARC)?.message(Viewunite.Arc.STAT)?.let(::rewriteStat)
    for (module in introductionTabs(reply).flatMap { it.messages(Viewunite.IntroductionTab.MODULES) }) {
        module.message(Viewunite.Module.UGC_SEASON)
            ?.messages(Viewunite.UgcSeasons.SECTION)
            ?.flatMap { it.messages(Viewunite.UgcSection.EPISODES) }
            ?.forEach { episode ->
                episode.message(Viewunite.UgcEpisode.VT)?.let(::rewriteStatInfo)
                episode.message(Viewunite.UgcEpisode.DANMAKU)?.let(::rewriteStatInfo)
            }
        module.message(Viewunite.Module.RELATES)
            ?.messages(Viewunite.Relates.CARDS)
            ?.forEach(::rewriteRelateCard)
    }
}

private fun editRelatesFeed(reply: ProtoMessage) {
    reply.messages(Viewunite.RelatesFeedReply.RELATES).forEach(::rewriteRelateCard)
}

private fun editViewEndPage(reply: ProtoMessage) {
    reply.messages(Viewunite.ViewEndPageReply.RELATES)
        .mapNotNull { it.message(Viewunite.ViewEndPageCard.RELATE) }
        .forEach(::rewriteRelateCard)
}

private fun editAsync(reply: ProtoMessage) {
    asyncRelates(reply).forEach { it.forEach(::rewriteRelateCard) }
}

private fun editSearch(reply: ProtoMessage, itemsField: Int) {
    for (item in reply.messages(itemsField)) {
        for (spec in SEARCH_CARD_SPECS) {
            val card = item.message(spec.cardField) ?: continue
            if (card.varint(spec.iconTypeField) == SEARCH_ICON_TYPE_PLAYTIME) continue
            val play = card.varint(spec.playField)?.takeIf { it > 0L } ?: continue
            val raw = card.string(spec.viewContentField) ?: continue
            val expanded = expandAbbreviated(raw, play)
            if (expanded != raw) card.setString(spec.viewContentField, expanded)
        }
    }
}

internal val fullNumber = Feature(
    key = Features.FULL_NUMBER,
    title = "完整数字显示",
    category = Category.PLAYER,
    topic = Topic.PLAYER_NUMBER,
    defaultOn = false,
    rules = listOf(
        Rule.Method(MethodRef(LOCALIZATION_FORMAT, "a", listOf(LOCALIZATION_RULE, "long", "int", "boolean"))) { call ->
            val value = call.args.getOrNull(1) as? Long ?: return@Method Outcome.Proceed
            if (value in -999L..999L) Outcome.Proceed else Outcome.Return(value.toString())
        },
        Rule.Method(MethodRef(LEGACY_NUMBER_FORMAT, "format", listOf("long", "java.lang.String"))) { call ->
            val value = call.args.firstOrNull() as? Long ?: return@Method Outcome.Proceed
            if (value < 10_000L) Outcome.Proceed else Outcome.Return(value.toString())
        },
        Rule.Moss("${Viewunite.SERVICE}/View") { ProtoMessage.edit(it, ::editView) },
        Rule.Moss("${Viewunite.SERVICE}/RelatesFeed") { ProtoMessage.edit(it, ::editRelatesFeed) },
        Rule.Moss("${Viewunite.SERVICE}/ViewEndPage") { ProtoMessage.edit(it, ::editViewEndPage) },
        Rule.Moss("${Viewunite.SERVICE}/AIRelateAsync") { ProtoMessage.edit(it, ::editAsync) },
        Rule.Moss("$SEARCH_SERVICE/SearchAll") { bytes -> ProtoMessage.edit(bytes) { editSearch(it, SEARCH_ALL_ITEMS) } },
        Rule.Moss("$SEARCH_SERVICE/SearchByType") { bytes -> ProtoMessage.edit(bytes) { editSearch(it, SEARCH_BY_TYPE_ITEMS) } },
    ),
)
