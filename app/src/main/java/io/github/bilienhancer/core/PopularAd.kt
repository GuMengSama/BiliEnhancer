package io.github.bilienhancer.core

private object PopularReply {
    const val ITEMS = 1
}

private object PopularCard {
    const val SMALL_COVER_V5_AD = 11
    val ITEMS = 1..12
}

private object PopularCardItem {
    const val BASE = 1
}

private object CardBase {
    const val AD_INFO = 12
}

private object CardAdInfo {
    const val IS_AD = 9
    const val NATURE_AD = 17
}

private fun marksAd(adInfo: ProtoMessage): Boolean =
    (adInfo.varint(CardAdInfo.IS_AD) ?: 0L) != 0L || (adInfo.varint(CardAdInfo.NATURE_AD) ?: 0L) != 0L

private fun isAdCard(card: ProtoMessage): Boolean =
    card.has(PopularCard.SMALL_COVER_V5_AD) || PopularCard.ITEMS.any { item ->
        card.message(item)?.message(PopularCardItem.BASE)?.message(CardBase.AD_INFO)?.let(::marksAd) == true
    }

internal val popularAd = Feature(
    key = Features.POPULAR_AD,
    title = "屏蔽热门广告",
    summary = "移除热门页的广告卡片，包括带广告标记的普通视频卡片，榜单入口和其他视频照常显示。",
    category = Category.AD,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("bilibili.app.show.v1.Popular/Index") { bytes ->
            ProtoMessage.edit(bytes) { it.removeIf(PopularReply.ITEMS, ::isAdCard) }
        },
    ),
)
