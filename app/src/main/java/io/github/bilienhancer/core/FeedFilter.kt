package io.github.bilienhancer.core

internal enum class FeedCardKind(
    val key: String,
    val label: String,
    val bannerType: String? = null,
) {
    PICTURE("picture", "图文") {
        override fun matches(cardType: String?, cardGoto: String?, goTo: String?, uri: String?): Boolean =
            cardGoto in PICTURE_GOTOS || goTo in PICTURE_GOTOS
    },
    GAME("game", "游戏推广") {
        override fun matches(cardType: String?, cardGoto: String?, goTo: String?, uri: String?): Boolean =
            isGameToken(cardGoto) || isGameToken(goTo) || isGameToken(cardType) || isGameUri(uri)
    },
    LIVE("live", "直播", bannerType = "inline_live") {
        override fun matches(cardType: String?, cardGoto: String?, goTo: String?, uri: String?): Boolean =
            cardGoto in LIVE_GOTOS || goTo in LIVE_GOTOS
    },
    CHEESE("cheese", "课堂") {
        override fun matches(cardType: String?, cardGoto: String?, goTo: String?, uri: String?): Boolean =
            cardGoto in CHEESE_GOTOS || goTo in CHEESE_GOTOS || isCheeseUri(uri)
    },
    BANGUMI("bangumi", "番剧", bannerType = "inline_pgc") {
        override fun matches(cardType: String?, cardGoto: String?, goTo: String?, uri: String?): Boolean =
            cardGoto in BANGUMI_GOTOS || goTo in BANGUMI_GOTOS || cardType == "ogv_small_cover"
    },
    VERTICAL("vertical", "竖屏") {
        override fun matches(cardType: String?, cardGoto: String?, goTo: String?, uri: String?): Boolean =
            cardGoto in VERTICAL_GOTOS || goTo in VERTICAL_GOTOS || cardType?.startsWith("vertical_") == true
    },
    LARGE("large", "大屏") {
        override fun matches(cardType: String?, cardGoto: String?, goTo: String?, uri: String?): Boolean =
            cardType != null && (cardType.startsWith("large_cover") || cardType.contains("_large_")) && !cardType.contains("_single")
    },
    ;

    abstract fun matches(cardType: String?, cardGoto: String?, goTo: String?, uri: String?): Boolean

    companion object {
        private val PICTURE_GOTOS = setOf("picture", "article", "article_s", "hot_dynamic", "dynamic", "opus")
        private val LIVE_GOTOS = setOf("live", "inline_live")
        private val CHEESE_GOTOS = setOf("ketang", "cheese", "ogv_cheese", "pugv")
        private val BANGUMI_GOTOS = setOf("bangumi", "bangumi_rcmd", "pgc", "ogv", "inline_pgc")
        private val VERTICAL_GOTOS = setOf("vertical_av", "story", "ai_story")

        private fun isGameToken(value: String?): Boolean = value == "game" || value?.startsWith("game_") == true

        private fun isGameUri(uri: String?): Boolean =
            uri != null && (
                uri.startsWith("bilibili://game_center/") ||
                    uri.startsWith("bilibili://game/") ||
                    uri.startsWith("https://www.biligame.com/")
                )

        private fun isCheeseUri(uri: String?): Boolean =
            uri != null && (
                "/cheese/" in uri ||
                    uri.startsWith("bilibili://cheese/") ||
                    uri.startsWith("bilibili://pugv/")
                )
    }
}

private class FeedKindHost(loader: ClassLoader) {
    private val data = Class.forName(PEGASUS_BASE_DATA, false, loader)
    private val cardType = data.getMethod("getCardType")
    private val cardGoto = data.getMethod("getCardGoto")
    private val goTo = data.getMethod("getGoTo")
    private val uri = data.getMethod("getUri")

    fun isData(item: Any): Boolean = data.isInstance(item)

    fun cardType(item: Any): String? = cardType.invoke(item) as? String

    fun cardGoto(item: Any): String? = cardGoto.invoke(item) as? String

    fun goTo(item: Any): String? = goTo.invoke(item) as? String

    fun uri(item: Any): String? = uri.invoke(item) as? String
}

private class FeedTitleHost(loader: ClassLoader) {
    private val data = Class.forName(PEGASUS_BASE_DATA, false, loader)
    private val title = data.getMethod("getTitle")

    fun titleOf(item: Any): String? =
        if (data.isInstance(item)) title.invoke(item) as? String else null
}

private val feedFilterTypes = MultiChoiceSetting(
    "feed_filter_types",
    "过滤的卡片类型",
    FeedCardKind.entries.map { ChoiceOption(it.key, it.label) },
)

private fun dropCardKinds(call: Call): Outcome {
    val selected = feedFilterTypes.value
    if (selected.isEmpty()) return Outcome.Proceed
    val selectedKinds = FeedCardKind.entries.filter { it.key in selected }
    if (selectedKinds.isEmpty()) return Outcome.Proceed
    val items = call.args[0] as? List<*> ?: return Outcome.Proceed
    val bannerTypes = selectedKinds.mapNotNullTo(HashSet()) { it.bannerType }
    val host = FeedKindHost(call.loader)
    val kept = ArrayList<Any?>(items.size)
    var changed = false
    for (item in items) {
        if (item == null || !host.isData(item)) {
            kept.add(item)
            continue
        }
        val cardType = host.cardType(item)
        val cardGoto = host.cardGoto(item)
        val goTo = host.goTo(item)
        val uri = host.uri(item)
        when {
            selectedKinds.any { it.matches(cardType, cardGoto, goTo, uri) } -> {
                Blocked.add(1)
                changed = true
            }
            cardType in PEGASUS_BANNER_CARDS && bannerTypes.isNotEmpty() -> {
                when (stripBannerItems(item) { banner -> (pegasusSerialized(banner, PegasusSerialName.TYPE).get(banner) as? String) in bannerTypes }) {
                    Banners.UNTOUCHED -> kept.add(item)
                    Banners.STRIPPED -> {
                        kept.add(item)
                        changed = true
                    }
                    Banners.EMPTIED -> changed = true
                }
            }
            else -> kept.add(item)
        }
    }
    return if (changed) Outcome.Rewrite(listOf(kept, call.args[1], call.args[2])) else Outcome.Proceed
}

internal val feedFilter = Feature(
    key = Features.FEED_FILTER,
    tally = Tally.ITEMS,
    title = "过滤推荐流卡片",
    summary = "按类型移除首页推荐流中的图文、游戏推广、直播、课堂、番剧、竖屏或大屏卡片。",
    category = Category.HOME,
    defaultOn = false,
    setting = feedFilterTypes,
    rules = listOf(Rule.Method(PEGASUS_RESPONSE_CTOR, decide = ::dropCardKinds)),
)

private val feedKeywordsSetting = LinesSetting(
    "feed_filter_keywords",
    "屏蔽的标题关键词",
    "卡片标题包含任一关键词即屏蔽，不分大小写；用 /…/ 包起来的一项按正则表达式匹配",
    invalid = { matcherOf(it) == null },
)

private val compiledFeedKeywords = CompiledMatchers(feedKeywordsSetting)

private fun dropTitleKeywords(call: Call): Outcome {
    val matchers = compiledFeedKeywords.matchers()
    if (matchers.isEmpty()) return Outcome.Proceed
    val items = call.args[0] as? List<*> ?: return Outcome.Proceed
    val host = FeedTitleHost(call.loader)
    val kept = ArrayList<Any?>(items.size)
    var changed = false
    for (item in items) {
        val title = if (item != null) host.titleOf(item) else null
        if (title != null && matchers.any { it.matches(title) }) {
            Blocked.add(1)
            changed = true
        } else {
            kept.add(item)
        }
    }
    return if (changed) Outcome.Rewrite(listOf(kept, call.args[1], call.args[2])) else Outcome.Proceed
}

internal val feedKeyword = Feature(
    key = Features.FEED_KEYWORD,
    tally = Tally.ITEMS,
    title = "按关键词屏蔽推荐流",
    summary = "按关键词或 /…/ 正则屏蔽标题匹配的推荐流卡片。",
    category = Category.HOME,
    defaultOn = false,
    setting = feedKeywordsSetting,
    rules = listOf(Rule.Method(PEGASUS_RESPONSE_CTOR, decide = ::dropTitleKeywords)),
)
