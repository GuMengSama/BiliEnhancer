package io.github.bilienhancer.core

internal val cardRadius = IntSetting("floating_cards_radius", "卡片圆角", 4..32 step 4, 12) { "$it dp" }

internal val cardGap = IntSetting("floating_cards_gap", "卡片间距", 8..20 step 4, 12) { "$it dp" }

/** What the box behind a card's text is made of: plain, or the cover above it, blurred. */
internal enum class CardMaterialStyle(val label: String) {
    ORIGINAL("原版"),
    ACRYLIC("亚克力"),
}

internal val cardMaterial = IntSetting("floating_cards_material", "卡片材质", CardMaterialStyle.entries.indices, 0) { CardMaterialStyle.entries[it].label }

/** What Bilibili itself leaves between two cards of 推荐 on a phone, in dp. */
internal const val HOST_CARD_GAP = 5

/** What it leaves between two posts of 关注. */
internal const val HOST_POST_GAP = 10

object CardListHost {
    /** Set once by the host runtime before the hooks install. Whether the list, about to show, is one with cards. */
    @Volatile var style: ((Any) -> Boolean)? = null
}

/** Bilibili ships this library with its own names, so it has no fingerprint. */
internal val LIST_ATTACHED = MethodRef("androidx.recyclerview.widget.RecyclerView", "onAttachedToWindow")

internal val floatingCards = Feature(
    key = Features.FLOATING_CARDS,
    title = "悬浮视频卡片",
    summary = "首页推荐和关注页改为大圆角卡片，两侧留白",
    category = Category.HOME,
    topic = Topic.HOME_ENTRY,
    defaultOn = false,
    needsRestart = true,
    setting = cardRadius,
    extraSettings = listOf(cardGap, cardMaterial),
    rules = listOf(
        Rule.Method(LIST_ATTACHED) { call ->
            if (CardListHost.style?.invoke(checkNotNull(call.receiver)) == true) Outcome.Watched else Outcome.Proceed
        },
    ),
)
