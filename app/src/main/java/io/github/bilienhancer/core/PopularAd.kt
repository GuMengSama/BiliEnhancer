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
    adInfo.bool(CardAdInfo.IS_AD) == true || adInfo.bool(CardAdInfo.NATURE_AD) == true

private fun isAdCard(card: ProtoMessage): Boolean =
    card.has(PopularCard.SMALL_COVER_V5_AD) || PopularCard.ITEMS.any { item ->
        card.message(item)?.message(PopularCardItem.BASE)?.message(CardBase.AD_INFO)?.let(::marksAd) == true
    }

internal val popularAd = Feature(
    key = Features.POPULAR_AD,
    tally = Tally.ITEMS,
    title = "屏蔽热门广告",
    summary = "移除热门页的广告与带广告标记的视频卡片。",
    category = Category.HOME,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("bilibili.app.show.v1.Popular/Index") { bytes ->
            ProtoMessage.edit(bytes) { Blocked.add(it.removeIf(PopularReply.ITEMS, ::isAdCard)) }
        },
    ),
)
