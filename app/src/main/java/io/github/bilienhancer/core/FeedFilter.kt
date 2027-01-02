package io.github.bilienhancer.core

import java.lang.ref.WeakReference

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
    BANNER("banner", "轮播图") {
        override fun matches(cardType: String?, cardGoto: String?, goTo: String?, uri: String?): Boolean =
            cardType in PEGASUS_BANNER_CARDS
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

internal class FeedKindHost(loader: ClassLoader) {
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
    return if (changed) rewritePegasusItems(call, items, kept) else Outcome.Proceed
}

internal val feedFilter = Feature(
    key = Features.FEED_FILTER,
    tally = Tally.ITEMS,
    title = "过滤推荐流卡片",
    category = Category.HOME,
    topic = Topic.HOME_FEED,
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
    return if (changed) rewritePegasusItems(call, items, kept) else Outcome.Proceed
}

internal val feedKeyword = Feature(
    key = Features.FEED_KEYWORD,
    tally = Tally.ITEMS,
    title = "按关键词屏蔽推荐流",
    summary = "支持 /…/ 正则",
    category = Category.HOME,
    topic = Topic.HOME_FEED,
    defaultOn = false,
    setting = feedKeywordsSetting,
    rules = listOf(Rule.Method(PEGASUS_RESPONSE_CTOR, decide = ::dropTitleKeywords)),
)

private val feedVideoSettings = RecommendationSettings(Features.FEED_VIDEO)
private val videoGotos = setOf("av", "vertical_av", "story", "ai_story", "inline_av")

private fun Any.pegasusValue(name: String): Any? = pegasusField(this, name)?.get(this)

/**
 * ListConstKt's play count, total views and portrait play icons. 43 is named ICON_PORTRAIT too but shows no play mark,
 * so it is left to the label.
 */
private val viewIcons = setOf(1, 32, 40, 41, 42)

/** ListConstKt gives these one meaning each, such as 2 for people online and 33 for watch time. No label overrules them. */
private val namedIcons = 1..39

private fun Any.coverViews(): Long? {
    fun icon(slot: Int) = (pegasusValue("cover_left_icon_$slot") as? Number)?.toInt() ?: 0
    fun text(slot: Int) = pegasusValue("cover_left_text_$slot") as? String
    fun labeled(slot: Int) = text(slot)?.let { pegasusValue("cover_left_${slot}_content_description") == "${it}观看" } == true
    val slot = (1..2).firstOrNull { icon(it) in viewIcons || icon(it) !in namedIcons && labeled(it) }
    return when {
        slot != null -> displayedViews(text(slot))
        icon(1) == 0 -> text(1)?.takeIf { it.endsWith("播放") }?.let(::displayedViews)
        else -> null
    }
}

private fun FeedKindHost.video(item: Any): RecommendedVideo? {
    if (!isData(item)) return null
    val type = cardType(item)
    val goto = cardGoto(item)
    val target = goTo(item)?.takeIf { it.isNotBlank() } ?: goto
    if (target !in videoGotos || type in PEGASUS_BANNER_CARDS || FeedCardKind.BANGUMI.matches(type, goto, target, null)) return null
    val player = item.pegasusValue("player_args")
    fun number(owner: Any?, key: String) = (owner?.pegasusValue(key) as? Number)?.toLong()?.takeIf { it > 0 }
    val args = item.pegasusValue("args")
    val mid = number(args, "up_id") ?: number(item.pegasusValue("up_args"), "up_id")
    val aid = number(args, "aid") ?: number(player, "aid")
        ?: (item.pegasusValue("param") as? String)?.toLongOrNull()?.takeIf { it > 0 }
        ?: uri(item)?.let { link ->
            if (link.startsWith("bilibili://video/") || link.startsWith("bilibili://story/")) {
                link.substringBefore('?').substringAfterLast('/').toLongOrNull()?.takeIf { it > 0 }
            } else null
        }
    val duration = displayedDuration(item.pegasusValue("cover_right_text") as? String) ?: number(player, "duration")
    return RecommendedVideo(aid, duration, item.coverViews(), mid)
}

/** In the Android feed a promoted title can look like any other av. A cover test alone is unrelated. */
private fun restoreFeedOriginals(call: Call): Outcome {
    val items = call.args[0] as? List<*> ?: return Outcome.Proceed
    val host = FeedKindHost(call.loader)
    val candidates = items.mapNotNull { item ->
        if (item == null || !host.isData(item) || host.cardGoto(item) != "av") return@mapNotNull null
        val material = item.pegasusValue("material_id") as? Number ?: return@mapNotNull null
        if (material.toLong() <= 0 || item.pegasusValue("ad_info")?.pegasusValue("is_ad") == true) return@mapNotNull null
        val aid = host.video(item)?.aid ?: return@mapNotNull null
        item to RecommendationQuery.Video(aid)
    }
    if (candidates.isEmpty()) return Outcome.Proceed
    FilterPass.looksUp()
    val details = RecommendationHost.lookup(candidates.mapTo(linkedSetOf()) { it.second }, false)
    val restored = candidates.count { (item, query) ->
        val original = details[query]?.original ?: return@count false
        item.restoreOriginal(original)
    }
    if (restored == 0) return Outcome.Proceed
    Trail.note(Features.FEED_ORIGINAL, EventCode.FEED_RESTORED, restored)
    return Outcome.Watched
}

/** Check both fields before changing either. Keep the rest of the accessibility label, including the counters. */
private fun Any.restoreOriginal(original: OriginalVideoCard): Boolean {
    val title = pegasusField(this, "title") ?: return false
    val cover = pegasusField(this, "cover") ?: return false
    val oldTitle = title.get(this) as? String ?: return false
    val oldCover = cover.get(this) as? String ?: return false
    if (oldTitle == original.title && oldCover == original.cover) return false
    title.set(this, original.title)
    cover.set(this, original.cover)
    val spoken = pegasusField(this, "talk_back")
    val label = spoken?.get(this) as? String
    if (label != null && oldTitle.isNotBlank() && oldTitle != original.title && oldTitle in label) {
        spoken.set(this, label.replaceFirst(oldTitle, original.title))
    }
    return true
}

internal val feedOriginal = Feature(
    key = Features.FEED_ORIGINAL,
    title = "还原首页视频的标题和封面",
    summary = "首页推荐的标题或封面与实际不符时，优先显示视频详情页的标题和封面。下拉刷新生效",
    category = Category.HOME,
    topic = Topic.HOME_FEED,
    rules = listOf(Rule.Method(PEGASUS_RESPONSE_CTOR, decide = ::restoreFeedOriginals)),
)

/**
 * PegasusResponse.copy reuses the same card objects when balancing columns. Once the host has laid
 * them out, a late lookup must not punch a new hole in a row. A fresh response gets fresh objects.
 */
private object KeptFeedVideos {
    private class Kept(item: Any, val filter: RecommendationFilter) : WeakReference<Any>(item)

    private val recent = ArrayDeque<Kept>()

    @Synchronized
    fun contains(item: Any, filter: RecommendationFilter): Boolean {
        return recent.any { it.get() === item && it.filter == filter }
    }

    @Synchronized
    fun remember(item: Any, filter: RecommendationFilter) {
        if (recent.size == 256) {
            recent.removeAll { it.get() == null }
            if (recent.size == 256) recent.removeFirst()
        }
        recent.addLast(Kept(item, filter))
    }
}

private fun dropFeedVideos(call: Call): Outcome {
    val filter = feedVideoSettings.filter() ?: return Outcome.Proceed
    if (filter.needsDetails) FilterPass.looksUp()
    val items = call.args[0] as? List<*> ?: return Outcome.Proceed
    val host = FeedKindHost(call.loader)
    val videos = buildMap {
        items.forEachIndexed { index, item ->
            if (item == null || filter.needsDetails && KeptFeedVideos.contains(item, filter)) return@forEachIndexed
            host.video(item)?.let { put(index, it) }
        }
    }
    val blocked = filter.blocked(videos)
    if (filter.needsDetails) {
        for (index in videos.keys) if (index !in blocked) KeptFeedVideos.remember(items[index]!!, filter)
    }
    if (blocked.isEmpty()) return Outcome.Proceed
    Blocked.add(blocked.size)
    return rewritePegasusItems(call, items, items.filterIndexed { index, _ -> index !in blocked })
}

internal val feedVideo = Feature(
    key = Features.FEED_VIDEO,
    title = "按条件过滤首页推荐视频",
    summary = "$RECOMMENDATION_SUMMARY。条件过严可能出现空页，请下拉刷新",
    tally = Tally.ITEMS,
    category = Category.HOME,
    topic = Topic.HOME_FEED,
    setting = feedVideoSettings.duration,
    extraSettings = with(feedVideoSettings) { listOf(level, views, days) },
    rules = listOf(Rule.Method(PEGASUS_RESPONSE_CTOR, decide = ::dropFeedVideos)),
)
