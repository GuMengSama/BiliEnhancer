package io.github.bilienhancer.core

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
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
                    message(2) { string(1, "next page") }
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
        assertEquals(typeOptions.mapValues { it.value.first }, (relateFilter.setting as MultiChoiceSetting).options.associate { it.key to it.label })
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
    fun endPageHalfAndAsyncCmAreLeftToRelateAd() {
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
}
