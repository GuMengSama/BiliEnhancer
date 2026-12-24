package io.github.bilienhancer.core

/** Ad cards are left to [relateAd]. */
private enum class RelateCardKind(val key: String, val label: String, vararg val types: Long) {
    VIDEO("video", "普通视频", Viewunite.RelateCardType.AV),
    // Despite their names, the other two open an episode and a season as well.
    BANGUMI(
        "bangumi", "番剧影视",
        Viewunite.RelateCardType.BANGUMI, Viewunite.RelateCardType.BANGUMI_AV, Viewunite.RelateCardType.BANGUMI_UGC,
    ),
    RESOURCE("resource", "会员购与资源", Viewunite.RelateCardType.RESOURCE),
    GAME("game", "游戏", Viewunite.RelateCardType.GAME),
    LIVE("live", "直播", Viewunite.RelateCardType.LIVE),
    AI("ai", "AI 推荐视频", Viewunite.RelateCardType.AI_RECOMMEND),
    SPECIAL("special", "专题", Viewunite.RelateCardType.SPECIAL),
    COURSE("course", "课堂", Viewunite.RelateCardType.COURSE),
    MINI_PROGRAM("mini_program", "小程序", Viewunite.RelateCardType.MINI_PROGRAM),
    HISTORY("history", "历史视频", Viewunite.RelateCardType.HISTORY),
}

/** Drops the cards that [unwanted], read at call time, says yes to. When it is null the bytes pass through unparsed. */
private fun dropRules(unwanted: () -> ((ProtoMessage) -> Boolean)?): List<Rule> {
    fun rule(method: String, relatesOf: (ProtoMessage) -> List<RelateCards>) = Rule.Moss("${Viewunite.SERVICE}/$method") { bytes ->
        val drop = unwanted()
        if (drop == null) bytes else ProtoMessage.edit(bytes) { reply -> relatesOf(reply).forEach { it.drop(drop) } }
    }
    return listOf(
        rule("View", ::viewRelates),
        rule("RelatesFeed", ::feedRelates),
        rule("ViewEndPage", ::endPageRelates),
        rule("AIRelateAsync", ::asyncRelates),
    )
}

private val relateFilterTypes = MultiChoiceSetting(
    "relate_filter_types",
    "过滤的卡片类型",
    RelateCardKind.entries.map { ChoiceOption(it.key, it.label) },
)

private fun ofSelectedKind(): ((ProtoMessage) -> Boolean)? {
    val selected = relateFilterTypes.value
    val types = RelateCardKind.entries.filter { it.key in selected }.flatMapTo(HashSet()) { it.types.asList() }
    return if (types.isEmpty()) null else { card -> card.varint(Viewunite.RelateCard.RELATE_CARD_TYPE) in types }
}

internal val relateFilter = Feature(
    key = Features.RELATE_FILTER,
    tally = Tally.ITEMS,
    title = "过滤相关推荐卡片",
    summary = "过滤普通视频后，播放结束推荐和推荐连播也会失效",
    category = Category.PLAYER,
    defaultOn = false,
    setting = relateFilterTypes,
    rules = dropRules(::ofSelectedKind),
)

private val relateKeywordsSetting = LinesSetting(
    "relate_filter_keywords",
    "屏蔽的标题关键词",
    "卡片标题包含任一关键词即屏蔽，不分大小写；用 /…/ 包起来的一项按正则表达式匹配",
    invalid = { matcherOf(it) == null },
)

private val compiledRelateKeywords = CompiledMatchers(relateKeywordsSetting)

private fun withBlockedTitle(): ((ProtoMessage) -> Boolean)? {
    val matchers = compiledRelateKeywords.matchers()
    return if (matchers.isEmpty()) null else { card ->
        val info = card.message(Viewunite.RelateCard.BASIC_INFO)
        // The page can show either one.
        listOfNotNull(info?.string(Viewunite.CardBasicInfo.TITLE), info?.string(Viewunite.CardBasicInfo.TRANSLATED_TITLE))
            .any { title -> matchers.any { it.matches(title) } }
    }
}

internal val relateKeyword = Feature(
    key = Features.RELATE_KEYWORD,
    tally = Tally.ITEMS,
    title = "按关键词屏蔽相关推荐",
    summary = "支持 /…/ 正则",
    category = Category.PLAYER,
    defaultOn = false,
    setting = relateKeywordsSetting,
    rules = dropRules(::withBlockedTitle),
)
