package io.github.bilipure.core

private object SearchAllResponse {
    const val ITEM = 4
}

private object SearchByTypeResponse {
    const val ITEMS = 6
}

/** The `cardItem` oneof members that are ads, shops, games or paid courses. */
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
    ProtoMessage.edit(bytes) { it.removeIf(items, ::isPromoted) }

internal val searchAd = Feature(
    key = Features.SEARCH_AD,
    title = "屏蔽搜索广告",
    summary = "移除搜索结果里的广告、会员购商品、游戏、相关游戏和付费课程卡片，视频、用户、番剧、直播等正常结果照常显示。",
    category = Category.AD,
    defaultOn = true,
    rules = listOf(
        Rule.Moss("bilibili.polymer.app.search.v1.Search/SearchAll") { dropPromoted(it, SearchAllResponse.ITEM) },
        Rule.Moss("bilibili.polymer.app.search.v1.Search/SearchByType") { dropPromoted(it, SearchByTypeResponse.ITEMS) },
    ),
)
