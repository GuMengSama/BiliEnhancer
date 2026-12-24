package io.github.bilienhancer.core

private object SearchAllResponse {
    const val ITEM = 4
}

private object SearchByTypeResponse {
    const val ITEMS = 6
}

private object SearchItem {
    const val GAME = 11
    const val PURCHASE = 12
    const val CM = 25
    const val TOP_GAME = 29
    const val CHEESE = 51
    const val RELATED_GAME_CARD = 84
}

/** The promoted cards a person may be searching for, each with the [SearchItem] fields that carry it. */
private enum class SearchCardKind(val key: String, val label: String, vararg val fields: Int) {
    GAME("game", "游戏", SearchItem.GAME, SearchItem.TOP_GAME, SearchItem.RELATED_GAME_CARD),
    // Both event tickets (linktype `ticket`) and shop goods (`product`).
    PURCHASE("purchase", "会员购", SearchItem.PURCHASE),
    CHEESE("cheese", "课堂", SearchItem.CHEESE),
}

private val searchKeepTypes = MultiChoiceSetting(
    "search_ad_keep_types",
    "保留的卡片类型",
    SearchCardKind.entries.map { ChoiceOption(it.key, it.label) },
)

/** Advertisers' cards always go. The other promoted cards go unless the person keeps their type. */
private fun isPromoted(item: ProtoMessage): Boolean {
    if (item.has(SearchItem.CM)) return true
    val kept = searchKeepTypes.value
    return SearchCardKind.entries.any { it.key !in kept && it.fields.any(item::has) }
}

private fun dropPromoted(bytes: ByteArray, items: Int): ByteArray =
    ProtoMessage.edit(bytes) { Blocked.add(it.removeIf(items, ::isPromoted)) }

internal val searchAd = Feature(
    key = Features.SEARCH_AD,
    tally = Tally.ITEMS,
    title = "屏蔽搜索广告",
    category = Category.SEARCH,
    defaultOn = false,
    setting = searchKeepTypes,
    rules = listOf(
        Rule.Moss("bilibili.polymer.app.search.v1.Search/SearchAll") { dropPromoted(it, SearchAllResponse.ITEM) },
        Rule.Moss("bilibili.polymer.app.search.v1.Search/SearchByType") { dropPromoted(it, SearchByTypeResponse.ITEMS) },
    ),
)
