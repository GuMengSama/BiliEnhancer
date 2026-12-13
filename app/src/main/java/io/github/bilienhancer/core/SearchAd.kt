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
    val PROMOTED = intArrayOf(CM, PURCHASE, GAME, TOP_GAME, RELATED_GAME_CARD, CHEESE)
}

private fun isPromoted(item: ProtoMessage): Boolean = SearchItem.PROMOTED.any(item::has)

private fun dropPromoted(bytes: ByteArray, items: Int): ByteArray =
    ProtoMessage.edit(bytes) { Blocked.add(it.removeIf(items, ::isPromoted)) }

internal val searchAd = Feature(
    key = Features.SEARCH_AD,
    tally = Tally.ITEMS,
    title = "屏蔽搜索广告",
    summary = "移除搜索结果中的广告、商品、游戏和课程卡片。",
    category = Category.SEARCH,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("bilibili.polymer.app.search.v1.Search/SearchAll") { dropPromoted(it, SearchAllResponse.ITEM) },
        Rule.Moss("bilibili.polymer.app.search.v1.Search/SearchByType") { dropPromoted(it, SearchByTypeResponse.ITEMS) },
    ),
)
