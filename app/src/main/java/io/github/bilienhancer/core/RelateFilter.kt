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

/** The queue that background play and the mini player go on with. */
private object ContinuousPlay {
    const val RPC = "bilibili.app.view.v1.View/ContinuousPlay"

    object Reply {
        const val RELATES = 1
    }

    object Relate {
        const val TITLE = 3
    }
}

/** The host shows nothing for a card of this type. */
private val stubCard = ProtoMessage.build {
    it.setVarint(Viewunite.RelateCard.RELATE_CARD_TYPE, Viewunite.RelateCardType.UNKNOWN)
    it.addMessage(Viewunite.RelateCard.BASIC_INFO, ByteArray(0))
}

/** Each stubbed page makes the host load the next one, which would never end when a filter matches every card. */
private const val MAX_STUBBED_IN_A_ROW = 5

/**
 * How many RelatesFeed pages in a row got a [stubCard], across filters. They edit the same page one after the other,
 * so a page that keeps a card ends the row only when another page arrives: until then another filter may still empty it.
 */
private object StubbedPages {
    private var generation = 0L
    private var inARow = 0
    private var kept: ByteArray? = null

    @Synchronized
    fun begin(page: ByteArray): Long {
        if (kept != null && kept !== page) inARow = 0
        kept = null
        return generation
    }

    @Synchronized
    fun keep(page: ByteArray, started: Long) {
        if (generation == started) kept = page
    }

    /** False when the row is as long as it may get. */
    @Synchronized
    fun add(started: Long): Boolean {
        if (generation != started || inARow == MAX_STUBBED_IN_A_ROW) return false
        inARow++
        return true
    }

    @Synchronized
    fun reset() {
        generation++
        inARow = 0
        kept = null
    }
}

/** Null [unwanted] passes the bytes through unparsed. */
private fun dropCards(bytes: ByteArray, unwanted: ((ProtoMessage) -> Boolean)?, relatesOf: (ProtoMessage) -> List<RelateCards>): ByteArray =
    if (unwanted == null) bytes else ProtoMessage.edit(bytes) { reply -> relatesOf(reply).forEach { it.drop(unwanted) } }

private typealias FilterLists = (List<RelateCards>) -> Unit

private fun byCard(unwanted: ((ProtoMessage) -> Boolean)?): FilterLists? =
    unwanted?.let { drop -> { lists -> lists.forEach { it.drop(drop) } } }

/** The host stops loading more after a page without cards, so a page emptied here gets a [stubCard]. */
private fun dropFeedCards(bytes: ByteArray, filter: FilterLists?): ByteArray {
    if (filter == null) return bytes
    val started = StubbedPages.begin(bytes)
    val reply = ProtoMessage.parse(bytes)
    fun cards() = reply.messages(Viewunite.RelatesFeedReply.RELATES)
    if (cards().all { it.toByteArray().contentEquals(stubCard) }) return bytes
    filter(feedRelates(reply))
    if (cards().isNotEmpty()) return reply.toByteArray().also { StubbedPages.keep(it, started) }
    val next = reply.message(Viewunite.RelatesFeedReply.PAGINATION)?.string(Viewunite.Pagination.NEXT)
    if (!next.isNullOrEmpty() && StubbedPages.add(started)) reply.addMessage(Viewunite.RelatesFeedReply.RELATES, stubCard)
    return reply.toByteArray()
}

/**
 * An ordinary video whose page lists no card gets no end page, so replay and share go missing with it. Lists that are all
 * emptied here get one [stubCard] if the reply [isUgc].
 */
private fun dropPageCards(
    bytes: ByteArray,
    filter: FilterLists?,
    relatesOf: (ProtoMessage) -> List<RelateCards>,
    isUgc: (ProtoMessage) -> Boolean,
): ByteArray {
    if (filter == null) return bytes
    return ProtoMessage.edit(bytes) { reply ->
        val lists = relatesOf(reply).filterNot(RelateCards::isEmpty)
        filter(lists)
        if (lists.all(RelateCards::isEmpty) && isUgc(reply)) lists.firstOrNull()?.add(stubCard)
    }
}

/** Bangumi pages have an end page of their own, where the stub is untested. */
private fun isUgcView(reply: ProtoMessage): Boolean =
    reply.message(Viewunite.ViewReply.VIEW_BASE)?.varint(Viewunite.ViewBase.BIZ_TYPE) == Viewunite.BizType.UGC

/** The detail tab, its subsequent pages, and the asynchronous replacement for the first page. */
private fun detailRules(filter: (firstPage: Boolean) -> FilterLists?): List<Rule> = listOf(
    Rule.Moss("${Viewunite.SERVICE}/View") {
        StubbedPages.reset()
        dropPageCards(it, filter(true), ::viewRelates, ::isUgcView)
    },
    Rule.Moss("${Viewunite.SERVICE}/RelatesFeed") { dropFeedCards(it, filter(false)) },
    // Only ordinary videos ask for it, and its list replaces the one from View.
    Rule.Moss("${Viewunite.SERVICE}/AIRelateAsync") { dropPageCards(it, filter(false), ::asyncRelates) { true } },
)

private fun dropRules(unwanted: () -> ((ProtoMessage) -> Boolean)?): List<Rule> =
    detailRules { byCard(unwanted()) } +
        Rule.Moss("${Viewunite.SERVICE}/ViewEndPage") { dropCards(it, unwanted(), ::endPageRelates) }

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
    summary = "过滤普通视频后，推荐连播也会失效",
    category = Category.PLAYER,
    topic = Topic.PLAYER_RELATE,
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

private fun withBlockedTitle(titlesOf: (ProtoMessage) -> List<String>): ((ProtoMessage) -> Boolean)? {
    val matchers = compiledRelateKeywords.matchers()
    return if (matchers.isEmpty()) null else { card -> titlesOf(card).any { title -> matchers.any { it.matches(title) } } }
}

private fun cardTitles(card: ProtoMessage): List<String> {
    val info = card.message(Viewunite.RelateCard.BASIC_INFO)
    // The page can show either one.
    return listOfNotNull(info?.string(Viewunite.CardBasicInfo.TITLE), info?.string(Viewunite.CardBasicInfo.TRANSLATED_TITLE))
}

private fun queueTitles(relate: ProtoMessage): List<String> = listOfNotNull(relate.string(ContinuousPlay.Relate.TITLE))

private fun queueRelates(reply: ProtoMessage): List<RelateCards> = listOf(RelateCards(reply, ContinuousPlay.Reply.RELATES))

internal val relateKeyword = Feature(
    key = Features.RELATE_KEYWORD,
    tally = Tally.ITEMS,
    title = "按关键词屏蔽相关推荐",
    summary = "支持 /…/ 正则",
    category = Category.PLAYER,
    topic = Topic.PLAYER_RELATE,
    defaultOn = false,
    setting = relateKeywordsSetting,
    rules = dropRules { withBlockedTitle(::cardTitles) } +
        Rule.Moss(ContinuousPlay.RPC) { dropCards(it, withBlockedTitle(::queueTitles), ::queueRelates) },
)

private val relateVideoSettings = RecommendationSettings(Features.RELATE_VIDEO)

private fun ProtoMessage.views(statField: Int): Long? {
    val vt = message(statField)?.message(Viewunite.Stat.VT) ?: return null
    if (vt.string(Viewunite.StatInfo.ICON) == Viewunite.StatInfo.PLAYTIME_ICON) return null
    return vt.varint(Viewunite.StatInfo.VALUE)?.takeIf { it >= 0 }
        ?: displayedViews(vt.string(Viewunite.StatInfo.PURE_TEXT)) ?: displayedViews(vt.string(Viewunite.StatInfo.TEXT))
}

private fun relatedVideo(card: ProtoMessage): RecommendedVideo? {
    val info = card.message(Viewunite.RelateCard.BASIC_INFO)
    val aid = info?.varint(Viewunite.CardBasicInfo.ID)
    val mid = info?.message(Viewunite.CardBasicInfo.AUTHOR)?.varint(Viewunite.Owner.MID)
    return when (card.varint(Viewunite.RelateCard.RELATE_CARD_TYPE)) {
        Viewunite.RelateCardType.AV -> {
            val av = card.message(Viewunite.RelateCard.AV)
            val duration = av?.varint(Viewunite.RelateAvCard.DURATION)?.takeIf { it > 0 }
                ?: displayedDuration(av?.string(Viewunite.RelateAvCard.DURATION_TEXT))
            RecommendedVideo(aid, duration, av?.views(Viewunite.RelateAvCard.STAT), mid)
        }
        Viewunite.RelateCardType.AI_RECOMMEND -> {
            val ai = card.message(Viewunite.RelateCard.AI_CARD)
            RecommendedVideo(
                ai?.varint(Viewunite.RelatedAiCard.AID)?.takeIf { it > 0 } ?: aid,
                ai?.varint(Viewunite.RelatedAiCard.DURATION)?.takeIf { it > 0 },
                ai?.views(Viewunite.RelatedAiCard.STAT),
                mid,
            )
        }
        Viewunite.RelateCardType.HISTORY -> {
            val history = card.message(Viewunite.RelateCard.HISTORY_AV)
            RecommendedVideo(aid, history?.varint(Viewunite.RelateHistoryAvCard.DURATION)?.takeIf { it > 0 }, null, mid)
        }
        else -> null
    }
}

private fun filterRelatedVideos(firstPage: Boolean): FilterLists? {
    val filter = relateVideoSettings.filter() ?: return null
    return { lists ->
        val videos = buildMap {
            lists.forEach { list -> list.forEach { card -> relatedVideo(card)?.let { put(card, it) } } }
        }
        val blocked = filter.blocked(videos, firstPage = firstPage)
        if (blocked.isNotEmpty()) lists.forEach { it.drop(blocked::contains) }
    }
}

internal val relateVideo = Feature(
    key = Features.RELATE_VIDEO,
    title = "按条件过滤视频下方推荐",
    summary = RECOMMENDATION_SUMMARY,
    tally = Tally.ITEMS,
    category = Category.PLAYER,
    topic = Topic.PLAYER_RELATE,
    setting = relateVideoSettings.duration,
    extraSettings = with(relateVideoSettings) { listOf(level, views, days) },
    rules = detailRules(::filterRelatedVideos),
)
