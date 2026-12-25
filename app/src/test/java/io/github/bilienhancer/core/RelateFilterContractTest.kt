package io.github.bilienhancer.core

import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val RELATES_FEED = "bilibili.app.viewunite.v1.View_RelatesFeed"

private const val VIDEO = 1L
private const val GAME = 4L
private const val CM = 5L
private const val LIVE = 6L

private const val BASIC_INFO_TITLE = 1
private const val BASIC_INFO_NOT_TITLE = 2
private const val BASIC_INFO_TRANSLATED_TITLE = 18
private const val BASIC_INFO_ID = 12

private const val RELATES_FEED_PAGINATION = 2
private const val PAGINATION_PAGE_SIZE = 1
private const val PAGINATION_NEXT = 2

/** How many emptied pages in a row get a stub. */
private const val STUB_LIMIT = 5

private const val CONTINUOUS_PLAY = "bilibili.app.view.v1.View/ContinuousPlay"
private const val CONTINUOUS_PLAY_RELATES = 1
private const val QUEUED_AID = 1
private const val QUEUED_TITLE = 3
private const val QUEUED_GOTO = 7

/** Option key to its label and card types. */
private val typeOptions = mapOf(
    "video" to ("普通视频" to setOf(1L)),
    "bangumi" to ("番剧影视" to setOf(2L, 8L, 9L)),
    "resource" to ("会员购与资源" to setOf(3L)),
    "game" to ("游戏" to setOf(4L)),
    "live" to ("直播" to setOf(6L)),
    "ai" to ("AI 推荐视频" to setOf(7L)),
    "special" to ("专题" to setOf(10L)),
    "course" to ("课堂" to setOf(11L)),
    "mini_program" to ("小程序" to setOf(12L)),
    "history" to ("历史视频" to setOf(13L)),
)

private val everyOption = typeOptions.keys.joinToString(",")

private val typesWithoutOption = setOf(0L, 5L, 14L, 99L)

private val everyType = (0L..14L) + 99L

private class Surface(val method: String, val reply: (List<ByteArray>) -> ByteArray, val cards: (ByteArray) -> List<ProtoMessage>)

class RelateFilterContractTest : ViewuniteTest() {
    private val config = Config(Features.all)

    /** Looks like a card every filter would drop, for the ad fields that are not cards. */
    private val ad = card(GAME, 900, "sponsor")

    private val surfaces = listOf(
        Surface(
            "View",
            reply = { cards ->
                viewReply(
                    tabModule(Viewunite.TabType.TAB_INTRODUCTION, module(Viewunite.ModuleType.BANNER), relates(cards), relates(cards)),
                    tabModule(Viewunite.TabType.TAB_REPLY),
                    cm = ad,
                )
            },
            cards = { cardsIn(introductionModules(it)) },
        ),
        Surface(
            "RelatesFeed",
            reply = { cards ->
                proto {
                    cards.forEach { message(Viewunite.RelatesFeedReply.RELATES, it) }
                    message(RELATES_FEED_PAGINATION) { string(PAGINATION_NEXT, "next page") }
                }
            },
            cards = { ProtoMessage.parse(it).messages(Viewunite.RelatesFeedReply.RELATES) },
        ),
        Surface(
            "ViewEndPage",
            reply = { cards ->
                proto {
                    cards.forEach { card ->
                        message(Viewunite.ViewEndPageReply.RELATES) {
                            message(Viewunite.ViewEndPageCard.RELATE, card)
                            string(15, "beside the card")
                        }
                    }
                    message(Viewunite.ViewEndPageReply.RELATES) { string(15, "no card") }
                    message(Viewunite.ViewEndPageReply.HALF, ad)
                }
            },
            cards = { reply ->
                ProtoMessage.parse(reply).messages(Viewunite.ViewEndPageReply.RELATES).mapNotNull { it.message(Viewunite.ViewEndPageCard.RELATE) }
            },
        ),
        Surface(
            "AIRelateAsync",
            reply = { cards ->
                proto {
                    message(Viewunite.AIRelateAsyncReply.CM, ad)
                    message(Viewunite.AIRelateAsyncReply.MODULE) {
                        message(Viewunite.AsyncModule.MODULES, relates(cards))
                        message(Viewunite.AsyncModule.MODULES, relates(cards))
                    }
                }
            },
            cards = { cardsIn(ProtoMessage.parse(it).message(Viewunite.AIRelateAsyncReply.MODULE)!!.messages(Viewunite.AsyncModule.MODULES)) },
        ),
    )

    private val captured = listOf("ad-video.bin", "plain-1.bin", "plain-2.bin").map { Triple(it, "View", fixture(viewFixtures, it)) } +
        Triple("ad-video-2.bin", "RelatesFeed", fixture(RELATES_FEED, "ad-video-2.bin"))

    private val filters = listOf(relateFilter, relateKeyword)

    /** Under the settings of [openVideo] both features drop [spam] and neither drops [wanted]. */
    private val spam = card(VIDEO, 1, "sponsor")
    private val wanted = card(LIVE, 2, "直播")

    /** Opening a video starts the count of stubbed pages over, which the features share for as long as the process lives. */
    @Before
    fun openVideo() {
        configure(types = "video", keywords = "sponsor")
        val page = surface("View").reply(listOf(wanted))
        for (feature in filters) {
            val _ = edit(feature, "View")(page)
        }
    }

    @After
    fun resetSettings() {
        config.reload(flags())
    }

    private fun configure(types: String? = null, keywords: String? = null, vararg on: Feature) {
        val strings = buildMap {
            types?.let { put("relate_filter_types", it) }
            keywords?.let { put("relate_filter_keywords", it) }
        }
        config.reload(flags(booleans = on.associate { it.key to true }, strings = strings))
    }

    private fun card(type: Long?, id: Long, title: String? = null, more: ProtoWriter.() -> Unit = {}) = proto {
        type?.let { varint(Viewunite.RelateCard.RELATE_CARD_TYPE, it) }
        message(Viewunite.RelateCard.BASIC_INFO) {
            title?.let { string(BASIC_INFO_TITLE, it) }
            varint(BASIC_INFO_ID, id)
        }
        more()
    }

    /** A message under 128 bytes whose length takes two bytes instead of one, which encoding it again would shorten. */
    private fun ProtoWriter.padded(number: Int, body: ByteArray) {
        val tag = number shl 3 or 2
        if (tag < 0x80) raw(tag) else raw(tag and 0x7F or 0x80, tag ushr 7)
        raw(body.size or 0x80, 0, *body.map { it.toInt() }.toIntArray())
    }

    private fun relates(cards: List<ByteArray>) = module(relatedRecommend) {
        message(Viewunite.Module.RELATES) { cards.forEach { message(Viewunite.Relates.CARDS, it) } }
    }

    private fun cardsIn(modules: List<ProtoMessage>) =
        modules.flatMap { it.message(Viewunite.Module.RELATES)?.messages(Viewunite.Relates.CARDS).orEmpty() }

    private fun surface(method: String) = surfaces.single { it.method == method }

    private fun typeOf(card: ProtoMessage) = card.varint(Viewunite.RelateCard.RELATE_CARD_TYPE)

    private fun titleOf(card: ProtoMessage) = card.message(Viewunite.RelateCard.BASIC_INFO)?.string(BASIC_INFO_TITLE)

    private fun feed(vararg cards: ByteArray, next: String? = "next page") = proto {
        cards.forEach { message(Viewunite.RelatesFeedReply.RELATES, it) }
        next?.let { message(RELATES_FEED_PAGINATION) { string(PAGINATION_NEXT, it) } }
    }

    private fun feedCards(reply: ByteArray) = ProtoMessage.parse(reply).messages(Viewunite.RelatesFeedReply.RELATES)

    private fun withoutFeedCards(reply: ByteArray) = ProtoMessage.edit(reply) { it.remove(Viewunite.RelatesFeedReply.RELATES) }

    /** [after] holds one card, the stub, and besides it exactly [rest]. */
    private fun assertStubbed(case: String, rest: ByteArray, after: ByteArray) {
        val stub = feedCards(after).also { assertEquals(case, 1, it.size) }.single()
        assertEquals(case, 0L, typeOf(stub))
        assertEquals(case, 0, stub.message(Viewunite.RelateCard.BASIC_INFO)?.toByteArray()?.size)
        assertEquals("$case: only a written type and an empty basic_info", 4, stub.toByteArray().size)
        assertArrayEquals(case, rest, withoutFeedCards(after))
    }

    /** Whether [feature] leaves a stub in a page it empties. */
    private fun stubs(feature: Feature): Boolean {
        val after = edit(feature, "RelatesFeed")(feed(spam, spam))
        if (feedCards(after).isEmpty()) return false.also { assertArrayEquals(feature.key, feed(), after) }
        assertStubbed(feature.key, feed(), after)
        return true
    }

    /** From a fresh count, [page] after page is stubbed up to the limit and never again. */
    private fun assertLimited(case: String, page: (Int) -> Boolean) =
        assertEquals(case, List(2 * STUB_LIMIT + 2) { it < STUB_LIMIT }, List(2 * STUB_LIMIT + 2, page))

    private fun queued(aid: Long, title: String?, goto: String = "av", more: ProtoWriter.() -> Unit = {}) = proto {
        varint(QUEUED_AID, aid)
        title?.let { string(QUEUED_TITLE, it) }
        string(QUEUED_GOTO, goto)
        more()
    }

    private fun queue(entries: List<ByteArray>) = proto {
        fixed32(200, 7)
        entries.forEach { message(CONTINUOUS_PLAY_RELATES, it) }
        message(RELATES_FEED_PAGINATION) { string(PAGINATION_NEXT, "next page") }
    }

    /** On every surface [feature] turns a reply holding [cards] into the very reply that held only [kept]. */
    private fun assertKeeps(feature: Feature, cards: List<ByteArray>, kept: List<ByteArray>, case: String) {
        for (surface in surfaces) {
            val after = edit(feature, surface.method)(surface.reply(cards))
            val expected = surface.reply(kept)
            assertEquals("$case on ${surface.method}", labels(surface.cards(expected)), labels(surface.cards(after)))
            assertArrayEquals("$case on ${surface.method}", expected, after)
        }
    }

    /** [feature] takes [removed] cards, those [drop] picks, out of a captured reply and changes nothing else in it. */
    private fun assertCaptured(feature: Feature, name: String, method: String, before: ByteArray, removed: Int, drop: (ProtoMessage) -> Boolean) {
        fun withoutCards(reply: ByteArray) = ProtoMessage.edit(reply) { root ->
            if (method == "RelatesFeed") {
                root.remove(Viewunite.RelatesFeedReply.RELATES)
            } else {
                introductionTabs(root).flatMap { it.messages(Viewunite.IntroductionTab.MODULES) }
                    .forEach { it.message(Viewunite.Module.RELATES)?.remove(Viewunite.Relates.CARDS) }
            }
        }
        val after = edit(feature, method)(before)
        if (removed == 0) return assertArrayEquals(name, before, after)
        val cards = surface(method).cards(before)
        assertEquals(name, removed, cards.size - surface(method).cards(after).size)
        assertSameBytes(cards.filterNot(drop), surface(method).cards(after))
        assertArrayEquals(name, withoutCards(before), withoutCards(after))
    }

    @Test
    fun theFeaturesAndTheirSettingsAreRegisteredAsAgreed() {
        val agreed = listOf(
            Triple(relateFilter, "relate_filter" to "过滤相关推荐卡片", "relate_filter_types" to "过滤的卡片类型"),
            Triple(relateKeyword, "relate_keyword" to "按关键词屏蔽相关推荐", "relate_filter_keywords" to "屏蔽的标题关键词"),
        )
        for ((feature, named, setting) in agreed) {
            assertSame(feature, Features.byKey(named.first))
            assertEquals(named, feature.key to feature.title)
            assertEquals(listOf(setting), feature.allSettings.map { it.key to it.title })
            assertEquals(Category.PLAYER, feature.category)
            assertEquals(Tally.ITEMS, feature.tally)
            assertFalse(feature.defaultOn)
            assertFalse(feature.needsRestart)
        }
        assertEquals("支持 /…/ 正则", relateKeyword.summary)
        assertEquals(typeOptions.map { it.key to it.value.first }, (relateFilter.setting as MultiChoiceSetting).options.map { it.key to it.label })
    }

    @Test
    fun eachTypeOptionDropsExactlyItsCardTypesOnEverySurface() {
        val cards = everyType.reversed().associateWith { card(it, 100 + it) }
        for ((key, option) in typeOptions) {
            configure(types = key)
            assertKeeps(relateFilter, cards.values.toList(), cards.filterKeys { it !in option.second }.values.toList(), key)
        }
    }

    @Test
    fun severalTypeOptionsDropTheUnionOfTheirTypes() {
        val cards = (everyType + everyType).mapIndexed { i, type -> type to card(type, i.toLong()) }
        configure(types = "live,bangumi,video")
        assertKeeps(relateFilter, cards.map { it.second }, cards.filter { it.first !in setOf(1L, 2L, 6L, 8L, 9L) }.map { it.second }, "live,bangumi,video")
    }

    @Test
    fun typesWithoutAnOptionSurviveWithEveryOptionSelected() {
        val cards = everyType.associateWith { card(it, 100 + it) }
        val untyped = card(null, 200)
        configure(types = everyOption)
        assertKeeps(relateFilter, cards.values + untyped, cards.filterKeys { it in typesWithoutOption }.values + untyped, "every option")
    }

    @Test
    fun capturedPagesLoseOnlyTheCardsOfTheSelectedType() {
        val removed = mapOf(
            "ad-video.bin" to mapOf("video" to 10, "live" to 1),
            "plain-1.bin" to mapOf("video" to 10, "live" to 1),
            "plain-2.bin" to mapOf("video" to 10, "bangumi" to 1),
            "ad-video-2.bin" to mapOf("video" to 10),
        )
        for ((key, option) in typeOptions) {
            configure(types = key)
            for ((name, method, before) in captured) {
                assertCaptured(relateFilter, "$key in $name", method, before, removed.getValue(name)[key] ?: 0) { typeOf(it) in option.second }
            }
        }
    }

    @Test
    fun capturedPagesLoseOnlyTheCardsWhoseTitleMatches() {
        val cases = listOf(
            Triple("ai", Regex("AI"), mapOf("ad-video.bin" to 3, "ad-video-2.bin" to 6)),
            Triple("/^ai/", Regex("^AI"), mapOf("ad-video.bin" to 1, "ad-video-2.bin" to 3)),
            Triple("大狗", Regex("大狗"), mapOf("ad-video.bin" to 1)),
            Triple("ep3", Regex("EP3"), mapOf("plain-2.bin" to 1)),
            Triple("没有这个标题", Regex("没有这个标题"), emptyMap()),
        )
        for ((line, title, removed) in cases) {
            configure(keywords = line)
            for ((name, method, before) in captured) {
                assertCaptured(relateKeyword, "$line in $name", method, before, removed[name] ?: 0) { card -> titleOf(card)?.let(title::containsMatchIn) == true }
            }
        }
    }

    @Test
    fun aCapturedPageWithoutRelatedCardsComesBackUnchanged() {
        val page = fixture(viewFixtures, "area-limit.bin")
        configure(types = everyOption, keywords = "/./")
        for (feature in listOf(relateFilter, relateKeyword)) assertArrayEquals(feature.key, page, edit(feature, "View")(page))
    }

    @Test
    fun keywordLinesMatchTitlesOnEverySurface() {
        val titles = listOf("限时 SponSor 推荐", "SPONSOR", "震惊！UC体标题", "深度科普：芯片架构", "a//b", "[推荐] a/b")
        val cards = titles.mapIndexed { i, title -> card(VIDEO, i.toLong(), title) }
        val cases = mapOf(
            "sponsor" to setOf(0, 1),
            "SPONSOR" to setOf(0, 1),
            "uC体" to setOf(2),
            "  sponsor \n\n芯片\n" to setOf(0, 1, 3),
            "/震惊.*体/" to setOf(2),
            "/^spon.+r$/" to setOf(1),
            "/uc|A\\/B/" to setOf(2, 5),
            "[推荐]" to setOf(5),
            "推荐|芯片" to emptySet(),
            "震惊.*体" to emptySet(),
            "//" to setOf(4),
            "a/b" to setOf(5),
            "/[/" to emptySet(),
            "/[/\nsponsor\n/(/" to setOf(0, 1),
            "没有这个标题" to emptySet(),
        )
        for ((lines, dropped) in cases) {
            configure(keywords = lines)
            assertKeeps(relateKeyword, cards, cards.filterIndexed { i, _ -> i !in dropped }, "\"$lines\"")
        }
    }

    @Test
    fun aKeywordDropsATitledCardOfAnyType() {
        val hits = (everyType + null).map { card(it, 1, "限时 SponSor 推荐") }
        val others = everyType.map { card(it, 2, "普通标题") }
        configure(keywords = "sponsor")
        assertKeeps(relateKeyword, hits.zip(others).flatMap { it.toList() } + hits.last(), others, "any type")
    }

    @Test
    fun aCardWithoutATitleIsKept() {
        val bare = proto { varint(Viewunite.RelateCard.RELATE_CARD_TYPE, VIDEO) }
        val untitled = listOf(card(VIDEO, 1), card(CM, 2), bare)
        configure(keywords = "sponsor\n/.*/")
        assertKeeps(relateKeyword, untitled + card(VIDEO, 3, "titled"), untitled, "no title")
        val empty = card(VIDEO, 4, "")
        configure(keywords = "sponsor\n/./")
        assertKeeps(relateKeyword, listOf(empty, card(VIDEO, 5, "titled")), listOf(empty), "empty title")
    }

    @Test
    fun aCardIsDroppedByEitherItsTitleOrItsTranslatedTitle() {
        fun translated(id: Long, title: String?, translation: String) = proto {
            varint(Viewunite.RelateCard.RELATE_CARD_TYPE, VIDEO)
            message(Viewunite.RelateCard.BASIC_INFO) {
                title?.let { string(BASIC_INFO_TITLE, it) }
                varint(BASIC_INFO_ID, id)
                string(BASIC_INFO_TRANSLATED_TITLE, translation)
            }
        }
        val kept = translated(1, "普通标题", "plain")
        configure(keywords = "sponsor")
        val cards = listOf(translated(2, "普通标题", "Sponsor"), kept, translated(3, "sponsor", "plain"), translated(4, null, "sponsor"))
        assertKeeps(relateKeyword, cards, listOf(kept), "translated title")
    }

    @Test
    fun textOutsideTheBasicInfoTitleIsNotMatched() {
        val hit = "sponsor"
        val cards = listOf(
            card(VIDEO, 1, "普通标题") { string(10, hit) },
            card(VIDEO, 2, "普通标题") { message(Viewunite.RelateCard.AV) { string(1, hit) } },
            card(3L, 3) { message(Viewunite.RelateCard.RESOURCE) { string(1, hit) } },
            proto {
                varint(Viewunite.RelateCard.RELATE_CARD_TYPE, VIDEO)
                message(Viewunite.RelateCard.BASIC_INFO) {
                    string(BASIC_INFO_TITLE, "普通标题")
                    string(BASIC_INFO_NOT_TITLE, hit)
                    varint(BASIC_INFO_ID, 4)
                    string(Viewunite.CardBasicInfo.FROM, hit)
                }
            },
        )
        configure(keywords = hit)
        assertKeeps(relateKeyword, cards + card(VIDEO, 5, hit), cards, "other text")
    }

    @Test
    fun endPageHalfAndAsyncCmAreLeftToTheAdFeatures() {
        configure(types = everyOption, keywords = "/.*/")
        val adFields = mapOf("ViewEndPage" to Viewunite.ViewEndPageReply.HALF, "AIRelateAsync" to Viewunite.AIRelateAsyncReply.CM)
        for ((method, field) in adFields) {
            val adOnly = proto { message(field, ad) }
            val withCards = surface(method).reply(listOf(card(VIDEO, 1, "sponsor"), card(CM, 2)))
            for (feature in listOf(relateFilter, relateKeyword)) {
                assertArrayEquals("${feature.key} $method", adOnly, edit(feature, method)(adOnly))
                val after = ProtoMessage.parse(edit(feature, method)(withCards))
                assertEquals("${feature.key} $method", listOf("5:2"), labels(surface(method).cards(after.toByteArray())).distinct())
                assertArrayEquals("${feature.key} $method", ad, after.message(field)?.toByteArray())
            }
        }
    }

    @Test
    fun withNothingSelectedOrNothingMatchedTheReplyIsUnchanged() {
        val cards = listOf(card(VIDEO, 1, "sponsor"), card(LIVE, 2, "直播"), card(null, 3))
        val relates = proto { padded(Viewunite.Relates.CARDS, card(VIDEO, 1, "sponsor")) }
        val padded = viewReply(tabModule(Viewunite.TabType.TAB_INTRODUCTION, module(relatedRecommend) { padded(Viewunite.Module.RELATES, relates) }))
        val idle = listOf(
            relateFilter to { configure(keywords = "sponsor") },
            relateFilter to { configure(types = "", keywords = "sponsor") },
            relateFilter to { configure(types = "game,no_such_option", keywords = "sponsor") },
            relateKeyword to { configure(types = "video,live") },
            relateKeyword to { configure(types = "video,live", keywords = " \n\n") },
            relateKeyword to { configure(types = "video,live", keywords = "没有这个标题\n/[/") },
        )
        idle.forEachIndexed { i, (feature, setUp) ->
            setUp()
            assertKeeps(feature, cards, cards, "case $i")
            assertArrayEquals("case $i", padded, edit(feature, "View")(padded))
            for ((name, method, before) in captured) assertArrayEquals("case $i $name", before, edit(feature, method)(before))
        }
    }

    @Test
    fun keptCardsKeepTheirOrderAndTheirBytes() {
        val kept = listOf(
            card(CM, 9, "z") { message(Viewunite.RelateCard.CM_STOCK) { string(1, "stock") } },
            card(99, 3, "普通标题") { fixed32(200, 7).fixed64(201, 8) },
            card(null, 7),
            proto {
                varint(Viewunite.RelateCard.RELATE_CARD_TYPE, 0)
                padded(Viewunite.RelateCard.BASIC_INFO, proto { varint(BASIC_INFO_ID, 1) })
            },
            card(CM, 9, "z"),
        )
        val dropped = card(VIDEO, 5, "sponsor")
        val cards = listOf(dropped) + kept.flatMap { listOf(it, dropped) }
        configure(types = "video", keywords = "sponsor")
        assertKeeps(relateFilter, cards, kept, "types")
        assertKeeps(relateKeyword, cards, kept, "keywords")
    }

    @Test
    fun theFiltersAndRelateAdGiveTheSameReplyInAnyOrder() {
        val features = listOf(relateAd, relateFilter, relateKeyword)
        val orders = features.flatMap { a -> (features - a).flatMap { b -> (features - a - b).map { c -> listOf(a, b, c) } } } +
            features.flatMap { a -> (features - a).map { b -> listOf(a, b) } }
        val cards = everyType.flatMap { type ->
            listOf(
                relateCard(type, 10 * type),
                relateCard(type, 10 * type + 1, from = "operation"),
                relateCard(type, 10 * type + 2, cmStock = true),
                card(type, 10 * type + 3, "sponsor"),
            )
        }
        // By type and id: what each feature takes on its own.
        val drops = mapOf<Feature, (Long, Long) -> Boolean>(
            relateAd to { type, id -> type in setOf(4L, 5L, 6L, 11L, 12L) || (type == 1L || type == 10L) && id % 10 == 1L },
            relateFilter to { type, _ -> type in setOf(2L, 6L, 8L, 9L) },
            relateKeyword to { _, id -> id % 10 == 3L },
        )
        configure(types = "bangumi,live", keywords = "sponsor")
        for (surface in surfaces) for (order in orders) {
            val case = "${surface.method}: ${order.joinToString { it.key }}"
            val after = order.fold(surface.reply(cards)) { reply, feature -> edit(feature, surface.method)(reply) }
            val survivors = cards.filter { bytes ->
                val card = ProtoMessage.parse(bytes)
                order.none { drops.getValue(it)(typeOf(card)!!, card.message(Viewunite.RelateCard.BASIC_INFO)!!.varint(BASIC_INFO_ID)!!) }
            }
            val expected = surface.reply(survivors).let { if (relateAd in order) edit(relateAd, surface.method)(it) else it }
            assertEquals(case, labels(surface.cards(surface.reply(survivors))), labels(surface.cards(after)))
            assertArrayEquals(case, expected, after)
        }
    }

    @Test
    fun everyRemovedCardIsCountedForTheFeatureThatIsOn() {
        val cards = listOf(card(VIDEO, 1, "sponsor"), card(LIVE, 2, "直播"), card(LIVE, 3), card(CM, 4, "sponsor"), card(VIDEO, 5, "sponsor"), card(VIDEO, 6))
        val types = "live"
        val keywords = "sponsor"
        val filtered = listOf("1:1", "5:4", "1:5", "1:6")
        val unmatched = listOf("6:2", "6:3", "1:6")
        for (surface in surfaces) {
            val counts = BlockCounts()
            val router = Router(listOf(relateAd, relateFilter, relateKeyword), config, RecordingLogger(), counts = counts)
            val before = surface.reply(cards)
            val copies = surface.cards(before).size / cards.size.toLong()
            fun after() = labels(surface.cards(router.applyMoss(route(surface.method), before))).distinct()

            configure(types, keywords)
            assertArrayEquals(surface.method, before, router.applyMoss(route(surface.method), before))
            assertEquals(surface.method, emptyMap<String, Long>(), counts.snapshot())

            configure(types, keywords, relateFilter)
            assertEquals(surface.method, filtered, after())
            assertEquals(surface.method, mapOf("relate_filter" to 2 * copies), counts.snapshot())

            configure(types, keywords, relateKeyword)
            assertEquals(surface.method, unmatched, after())
            assertEquals(surface.method, mapOf("relate_filter" to 2 * copies, "relate_keyword" to 3 * copies), counts.snapshot())

            configure(types, keywords, relateFilter, relateKeyword)
            assertEquals(surface.method, listOf("1:6"), after())
            assertEquals(surface.method, mapOf("relate_filter" to 4 * copies, "relate_keyword" to 6 * copies), counts.snapshot())
        }
    }

    @Test
    fun aPageEmptiedByAFeatureGetsOneStubAndKeepsTheRestByteForByte() {
        val pagination = proto {
            varint(PAGINATION_PAGE_SIZE, 20)
            padded(PAGINATION_NEXT, "下一页".toByteArray())
            fixed64(200, 8)
        }
        fun page(cards: List<ByteArray>) = proto {
            fixed32(200, 7)
            cards.forEach { padded(Viewunite.RelatesFeedReply.RELATES, it) }
            string(201, "between")
            cards.forEach { message(Viewunite.RelatesFeedReply.RELATES, it) }
            padded(RELATES_FEED_PAGINATION, pagination)
            string(202, "after")
        }
        for (feature in filters) {
            assertStubbed(feature.key, page(emptyList()), edit(feature, "RelatesFeed")(page(listOf(spam, spam))))
            assertStubbed("${feature.key}, one card", feed(), edit(feature, "RelatesFeed")(feed(spam)))
        }
    }

    @Test
    fun anEmptiedPageWithoutANextPageStaysEmpty() {
        val ends = mapOf(
            "no pagination" to proto {},
            "empty pagination" to proto { message(RELATES_FEED_PAGINATION) {} },
            "page size only" to proto { message(RELATES_FEED_PAGINATION) { varint(PAGINATION_PAGE_SIZE, 20) } },
            "empty next" to feed(next = ""),
        )
        for (feature in filters) for ((case, end) in ends) {
            assertArrayEquals("${feature.key} $case", end, edit(feature, "RelatesFeed")(feed(spam, spam, next = null) + end))
        }
    }

    @Test
    fun aPageThatArrivesEmptyIsUnchanged() {
        val padded = proto { padded(RELATES_FEED_PAGINATION, proto { string(PAGINATION_NEXT, "next page") }) }
        for (feature in filters) for (page in listOf(feed(), feed(next = null), feed(next = ""), padded)) {
            assertArrayEquals(feature.key, page, edit(feature, "RelatesFeed")(page))
        }
    }

    @Test
    fun aPageThatKeepsACardGetsNoStub() {
        for (feature in filters) for (kept in listOf(wanted, card(0L, 3), card(null, 4))) {
            assertArrayEquals(feature.key, feed(kept), edit(feature, "RelatesFeed")(feed(spam, kept, spam)))
        }
    }

    @Test
    fun aPageTheFeaturesEmptyTogetherGetsOneStubInEitherOrder() {
        val page = feed(card(VIDEO, 1, "普通标题"), card(LIVE, 2, "sponsor"), spam)
        for (order in listOf(filters, filters.reversed())) {
            openVideo()
            val case = order.first().key
            assertLimited(case) {
                val after = order.fold(page) { reply, feature -> edit(feature, "RelatesFeed")(reply) }
                feedCards(after).isNotEmpty().also { stubbed -> if (stubbed) assertStubbed(case, feed(), after) }
            }
        }
    }

    @Test
    fun aCapturedFeedPageEmptiedAfterRelateAdStillLeadsToTheNextOne() {
        val page = fixture(RELATES_FEED, "ad-video-2.bin")
        val withoutAds = edit(relateAd, "RelatesFeed")(page)
        assertEquals(10, feedCards(withoutAds).size)
        configure(types = "video", keywords = "/./")
        for (feature in filters) {
            val after = edit(feature, "RelatesFeed")(withoutAds)
            assertStubbed(feature.key, withoutFeedCards(page), after)
            assertEquals("cmVsYXRlNA==", ProtoMessage.parse(after).message(RELATES_FEED_PAGINATION)?.string(PAGINATION_NEXT))
        }
    }

    @Test
    fun ofTheOtherRepliesOnlyAnEmptiedAsyncOneGetsAStub() {
        fun replies(cards: List<ByteArray>): Map<String, ByteArray> {
            val next = proto { message(RELATES_FEED_PAGINATION) { string(PAGINATION_NEXT, "next page") } }
            return mapOf(
                "View" to surface("View").reply(cards) + next,
                "ViewEndPage" to proto {
                    cards.forEach { card -> message(Viewunite.ViewEndPageReply.RELATES) { message(Viewunite.ViewEndPageCard.RELATE, card) } }
                } + next,
                "AIRelateAsync" to proto {
                    message(Viewunite.AIRelateAsyncReply.MODULE) {
                        message(Viewunite.AsyncModule.MODULES, relates(cards))
                        string(PAGINATION_NEXT, "next page")
                    }
                },
            )
        }
        // Only ordinary videos ask for the async reply.
        val stub = proto { raw(0x08, 0, 0x62, 0) }
        val emptied = replies(emptyList()) + ("AIRelateAsync" to replies(listOf(stub)).getValue("AIRelateAsync"))
        for (feature in filters) for ((method, reply) in replies(listOf(spam, spam))) {
            assertArrayEquals("${feature.key} $method", emptied.getValue(method), edit(feature, method)(reply))
        }
        configure(types = everyOption, keywords = "/./")
        for (feature in filters) for ((name, method, page) in captured.filter { it.second == "View" }) {
            val after = edit(feature, method)(edit(relateAd, method)(page))
            assertEquals("${feature.key} $name", listOf(0L), surface(method).cards(after).map(::typeOf))
        }
    }

    @Test
    fun onlyAnOrdinaryVideosEmptiedViewGetsOneStub() {
        fun view(bizType: Long?, first: List<ByteArray>, second: List<ByteArray> = emptyList()) =
            (bizType?.let { proto { message(Viewunite.ViewReply.VIEW_BASE) { varint(Viewunite.ViewBase.BIZ_TYPE, it) } } } ?: ByteArray(0)) +
                viewReply(tabModule(Viewunite.TabType.TAB_INTRODUCTION, relates(first), relates(second)))
        val stub = proto { raw(0x08, 0, 0x62, 0) }
        for (feature in filters) {
            val filter = edit(feature, "View")
            assertArrayEquals(feature.key, view(1, listOf(stub)), filter(view(1, listOf(spam, spam), listOf(spam))))
            assertArrayEquals(feature.key, view(1, emptyList(), listOf(stub)), filter(view(1, emptyList(), listOf(spam))))
            assertArrayEquals(feature.key, view(1, emptyList(), listOf(wanted)), filter(view(1, listOf(spam), listOf(wanted))))
            assertArrayEquals(feature.key, view(1, emptyList()), filter(view(1, emptyList())))
            for (other in listOf(null, 0L, 2L, 3L)) {
                assertArrayEquals("${feature.key} $other", view(other, emptyList()), filter(view(other, listOf(spam))))
            }
        }
        configure(types = "video", keywords = "/.*/")
        val page = view(1, listOf(spam, wanted))
        for (order in listOf(listOf(relateAd) + filters, listOf(relateAd) + filters.reversed())) {
            assertArrayEquals(view(1, listOf(stub)), order.fold(page) { reply, feature -> edit(feature, "View")(reply) })
        }
    }

    @Test
    fun atMostFivePagesInARowAreStubbedOverBothFeatures() {
        val turns = mapOf<String, (Int) -> Feature>(
            "types only" to { relateFilter },
            "keywords only" to { relateKeyword },
            "alternating" to { filters[it % 2] },
            "types, then keywords" to { if (it < 3) relateFilter else relateKeyword },
            "keywords, then types" to { if (it < 3) relateKeyword else relateFilter },
        )
        for ((case, turn) in turns) {
            openVideo()
            assertLimited(case) { stubs(turn(it)) }
        }
    }

    @Test
    fun aStubIsLeftAloneByTheOtherFeaturesAndCountsOnceInAnyOrder() {
        val orders = listOf(relateAd, relateFilter, relateKeyword).let { all ->
            all.flatMap { a -> (all - a).flatMap { b -> (all - a - b).map { listOf(a, b, it) } } } + listOf(filters, filters.reversed())
        }
        val page = feed(spam, spam)
        for (order in orders) {
            openVideo()
            configure(types = everyOption, keywords = "sponsor\n/.*/")
            val case = order.joinToString { it.key }
            val dropper = order.first { it != relateAd }
            assertLimited(case) {
                val steps = order.runningFold(page) { reply, feature -> edit(feature, "RelatesFeed")(reply) }.drop(1)
                val emptied = steps[order.indexOf(dropper)]
                for (after in steps.drop(order.indexOf(dropper))) assertArrayEquals(case, emptied, after)
                feedCards(emptied).isNotEmpty().also { stubbed -> if (stubbed) assertStubbed(case, feed(), emptied) }
            }
        }
    }

    @Test
    fun aFeedPageThatKeepsACardStartsTheCountOver() {
        for (counted in filters) for (keeper in filters) for (page in listOf(feed(wanted), feed(spam, wanted))) for (stubbed in listOf(3, 7)) {
            openVideo()
            repeat(stubbed) { stubs(counted) }
            val _ = edit(keeper, "RelatesFeed")(page)
            assertLimited("${counted.key}, reset by ${keeper.key} after $stubbed") { stubs(counted) }
        }
    }

    @Test
    fun anyViewReplyStartsTheCountOver() {
        val replies = mapOf(
            "cards kept" to surface("View").reply(listOf(spam, wanted)),
            "nothing to drop" to surface("View").reply(listOf(wanted)),
            "emptied" to surface("View").reply(listOf(spam)),
            "no related cards" to fixture(viewFixtures, "area-limit.bin"),
            "captured" to fixture(viewFixtures, "plain-1.bin"),
        )
        for (counted in filters) for (viewer in filters) for ((case, reply) in replies) {
            openVideo()
            repeat(7) { stubs(counted) }
            val _ = edit(viewer, "View")(reply)
            assertLimited("${counted.key}, $case seen by ${viewer.key}") { stubs(counted) }
        }
    }

    @Test
    fun noOtherReplyChangesTheCount() {
        val others = buildList<Triple<String, Feature, ByteArray>> {
            for (feature in filters) {
                add(Triple("RelatesFeed", feature, feed()))
                add(Triple("RelatesFeed", feature, feed(spam, next = null)))
                add(Triple("RelatesFeed", feature, feed(spam, next = "")))
                for (method in listOf("ViewEndPage", "AIRelateAsync")) for (card in listOf(spam, wanted)) {
                    add(Triple(method, feature, surface(method).reply(listOf(card))))
                }
            }
            add(Triple("RelatesFeed", relateAd, feed(card(CM, 3))))
            add(Triple("RelatesFeed", relateAd, feed(spam)))
        }.map { (method, feature, reply) -> "${feature.key} $method" to { edit(feature, method)(reply) } } +
            listOf("sponsor", "普通标题").map { title ->
                "ContinuousPlay $title" to { relateKeyword.mossEdit(CONTINUOUS_PLAY, queue(listOf(queued(1, title)))) }
            }
        for (feature in filters) others.forEachIndexed { i, (case, send) ->
            openVideo()
            assertLimited("${feature.key}, $case ($i)") {
                val _ = send()
                stubs(feature)
            }
        }
    }

    @Test
    fun pagesArrivingTogetherShareTheLimit() {
        val threads = 8
        val pool = Executors.newFixedThreadPool(threads)
        try {
            repeat(300) { round ->
                openVideo()
                val start = CyclicBarrier(threads)
                val stubbed = List(threads) { i ->
                    pool.submit<Int> {
                        start.await()
                        List(3) { stubs(filters[i % 2]) }.count { it }
                    }
                }.sumOf { it.get() }
                assertEquals("round $round", STUB_LIMIT, stubbed)
            }
        } finally {
            pool.shutdownNow()
        }
    }

    /** A page [relateAd] empties gets no stub, so a filter has to see what it left. */
    @Test
    fun relateAdRunsBeforeTheFilters() {
        val features = listOf(relateAd, relateFilter, relateKeyword)
        assertEquals(features, Features.all.filter { it in features })
    }

    @Test
    fun relateAdAloneNeverLeavesAStub() {
        val ads = feed(card(CM, 1, "sponsor"), card(GAME, 2, "sponsor"))
        val emptied = edit(relateAd, "RelatesFeed")(ads)
        assertArrayEquals(feed(), emptied)
        for (feature in filters) assertArrayEquals(feature.key, emptied, edit(feature, "RelatesFeed")(emptied))
    }

    @Test
    fun stubsAreNotCountedAsBlocked() {
        val pages = 7
        val all = listOf(relateAd, relateFilter, relateKeyword)
        val cases = listOf(
            Triple(all, arrayOf(relateFilter), relateFilter),
            Triple(all, arrayOf(relateKeyword), relateKeyword),
            Triple(all, all.toTypedArray(), relateFilter),
            Triple(all.reversed(), all.toTypedArray(), relateKeyword),
        )
        for ((order, on, counted) in cases) {
            openVideo()
            val counts = BlockCounts()
            val router = Router(order, config, RecordingLogger(), counts = counts)
            configure("video", "sponsor", *on)
            val stubbed = List(pages) { feedCards(router.applyMoss(route("RelatesFeed"), feed(spam, spam, spam))).size }.sum()
            assertEquals(counted.key, STUB_LIMIT, stubbed)
            assertEquals(counted.key, mapOf(counted.key to 3L * pages), counts.snapshot())
        }
    }

    @Test
    fun keywordLinesDropQueuedVideosByTitle() {
        val titles = listOf("限时 SponSor 推荐", "SPONSOR", "震惊！UC体标题", "普通标题")
        val entries = titles.mapIndexed { i, title -> queued(i + 1L, title) }
        val cases = mapOf(
            "sponsor" to setOf(0, 1),
            "uC体" to setOf(2),
            "/^spon.+r$/" to setOf(1),
            "/震惊.*体/\n\n  限时  " to setOf(0, 2),
            "/[/\nSPONSOR" to setOf(0, 1),
        )
        for ((lines, dropped) in cases) {
            configure(keywords = lines)
            assertArrayEquals(lines, queue(entries.filterIndexed { i, _ -> i !in dropped }), relateKeyword.mossEdit(CONTINUOUS_PLAY, queue(entries)))
        }
        configure(keywords = "/./")
        assertArrayEquals("emptied", queue(emptyList()), relateKeyword.mossEdit(CONTINUOUS_PLAY, queue(entries)))
    }

    @Test
    fun keptQueuedVideosKeepTheirOrderAndTheirBytes() {
        val kept = listOf(
            queued(9, "普通标题") { fixed64(201, 8).padded(4, proto { string(2, "作者") }) },
            queued(3, null, goto = "bangumi"),
            queued(3, ""),
            queued(1, "普通标题") { string(10, "标题之后") },
        )
        fun reply(entries: List<ByteArray>, dropped: ByteArray?) = proto {
            string(202, "before")
            dropped?.let { message(CONTINUOUS_PLAY_RELATES, it) }
            for (entry in entries) {
                padded(CONTINUOUS_PLAY_RELATES, entry)
                dropped?.let { message(CONTINUOUS_PLAY_RELATES, it) }
            }
            string(203, "after")
        }
        configure(keywords = "sponsor")
        assertArrayEquals(reply(kept, null), relateKeyword.mossEdit(CONTINUOUS_PLAY, reply(kept, queued(5, "Sponsor"))))
    }

    @Test
    fun aQueueWithoutAMatchingTitleIsUnchanged() {
        val hit = "sponsor"
        val queue = proto {
            padded(CONTINUOUS_PLAY_RELATES, queued(1, "普通标题", goto = hit) {
                string(2, hit)
                message(4) { string(2, hit) }
                string(9, hit)
                message(12) { string(BASIC_INFO_TITLE, hit) }
                string(14, hit)
                string(18, hit)
            })
            padded(CONTINUOUS_PLAY_RELATES, queued(2, null))
            string(QUEUED_TITLE, hit)
        }
        for (lines in listOf(null, " \n\n", "/[/", hit, "没有这个标题")) {
            configure(types = everyOption, keywords = lines)
            assertArrayEquals("$lines", queue, relateKeyword.mossEdit(CONTINUOUS_PLAY, queue))
        }
    }

    @Test
    fun theTypeFilterStaysOutOfTheQueueAndTheKeywordsCountWhatTheyDropThere() {
        val entries = (1L..14L).map { queued(it, if (it % 2 == 0L) "sponsor" else "普通标题") }
        val counts = BlockCounts()
        val router = Router(listOf(relateAd, relateFilter, relateKeyword), config, RecordingLogger(), counts = counts)

        configure(everyOption, "sponsor", relateFilter)
        assertFalse(router.mossWanted(CONTINUOUS_PLAY))
        assertArrayEquals(queue(entries), router.applyMoss(CONTINUOUS_PLAY, queue(entries)))
        assertEquals(emptyMap<String, Long>(), counts.snapshot())

        configure(everyOption, "sponsor", relateFilter, relateKeyword)
        assertTrue(router.mossWanted(CONTINUOUS_PLAY))
        assertArrayEquals(queue(entries.filterIndexed { i, _ -> i % 2 == 0 }), router.applyMoss(CONTINUOUS_PLAY, queue(entries)))
        assertEquals(mapOf("relate_keyword" to 7L), counts.snapshot())
    }
}
