package io.github.bilienhancer.hook

import com.bilibili.adcommon.data.AdInfo
import com.bilibili.pegasus.data.base.PegasusResponse
import com.bilibili.pegasus.data.interestchoose.InterestChoose
import io.github.bilienhancer.core.Call
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.LinesSetting
import io.github.bilienhancer.core.MultiChoiceSetting
import io.github.bilienhancer.core.Outcome
import io.github.bilienhancer.core.flags
import io.github.bilienhancer.fakehost.feed.AdCard
import io.github.bilienhancer.fakehost.feed.BannerCard
import io.github.bilienhancer.fakehost.feed.BannerItem
import io.github.bilienhancer.fakehost.feed.FeedCard
import io.github.bilienhancer.fakehost.feed.PlainItem
import n120
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedFilterTest {
    private val rig = AdapterRig(registry = Features.all)
    private val points = rig.methodPoints().also { it.scanAll() }
    private val constructor = PegasusResponse::class.java.getConstructor(List::class.java, n120::class.java, InterestChoose::class.java)
    private val config = n120()
    private val interest = InterestChoose()

    @After
    fun resetSettings() {
        rig.config.reload(flags())
    }

    private fun configure(
        feedAd: Boolean = false,
        feedFilter: Boolean = false,
        feedKeyword: Boolean = false,
        types: String? = null,
        keywords: String? = null,
    ) {
        val strings = buildMap {
            if (types != null) put("feed_filter_types", types)
            if (keywords != null) put("feed_filter_keywords", keywords)
        }
        rig.config.reload(
            flags(
                booleans = mapOf(
                    Features.FEED_AD to feedAd,
                    Features.FEED_FILTER to feedFilter,
                    Features.FEED_KEYWORD to feedKeyword,
                ),
                strings = strings,
            ),
        )
    }

    private fun parse(items: List<Any?>): PegasusResponse =
        rig.xposed.call(constructor, null, items, config, interest) as PegasusResponse

    private fun status(key: String) = rig.router.featureStatuses(points.statuses()).first { it.key == key }.status

    private fun card(
        cardType: String? = "small_cover_v9",
        cardGoto: String? = "av",
        goTo: String? = cardGoto,
        title: String? = "普通视频",
        uri: String? = "bilibili://video/1",
        adInfo: AdInfo? = null,
    ) = FeedCard(cardType, cardGoto, goTo, adInfo, title, uri)

    private fun banner(vararg types: String, cardType: String = "banner_v8") =
        BannerCard(cardType, types.mapIndexed { index, type -> BannerItem(type, index.toLong()) }, null)

    private fun bannerTypes(card: BannerCard) = card.items().map { it.type() }

    @Test
    fun bothFilterFeaturesAreOffByDefaultInHomeCategoryWithExpectedSettings() {
        val filter = Features.byKey(Features.FEED_FILTER)!!
        val keyword = Features.byKey(Features.FEED_KEYWORD)!!
        assertFalse(filter.defaultOn)
        assertFalse(keyword.defaultOn)
        assertEquals(Category.HOME, filter.category)
        assertEquals(Category.HOME, keyword.category)
        assertTrue(filter.setting is MultiChoiceSetting)
        assertTrue(keyword.setting is LinesSetting)
    }

    @Test
    fun pictureKindDropsPictureCardsAndKeepsOrganicVideos() {
        val av = card(title = "普通投稿")
        val pictureCards = listOf(
            card(cardGoto = "picture", goTo = "picture"),
            card(cardGoto = "av", goTo = "article"),
            card(cardGoto = "article_s"),
            card(cardGoto = "hot_dynamic"),
            card(cardGoto = "dynamic"),
            card(cardGoto = "opus"),
        )
        val input = listOf(av) + pictureCards
        configure(feedFilter = true, types = "live")
        assertSame(input, parse(input).items)

        configure(feedFilter = true, types = "picture")
        assertEquals(listOf(av), parse(input).items)
        assertEquals(HookStatus.Active(1), status(Features.FEED_FILTER))
    }

    @Test
    fun gameKindDropsGameCardsByGotoTypeOrUri() {
        val av = card(title = "游戏攻略视频", uri = "bilibili://video/99")
        val games = listOf(
            card(cardGoto = "game"),
            card(cardGoto = "av", goTo = "game_s"),
            card(cardType = "game", cardGoto = "av"),
            card(cardType = "game_v2", cardGoto = "av"),
            card(uri = "bilibili://game_center/detail?id=1"),
            card(uri = "bilibili://game/123"),
            card(uri = "https://www.biligame.com/detail/?id=1"),
        )
        val input = listOf(av) + games
        configure(feedFilter = true, types = "picture")
        assertSame(input, parse(input).items)

        configure(feedFilter = true, types = "game")
        assertEquals(listOf(av), parse(input).items)
    }

    @Test
    fun liveKindDropsLiveCardsAndStripsInlineLiveBanners() {
        val av = card()
        val live = card(cardGoto = "live")
        val inlineLive = card(cardGoto = "av", goTo = "inline_live")
        val mixedBanner = banner("static", "inline_live", "inline_pgc")
        val onlyLiveBanner = banner("inline_live", cardType = "banner_single_v8")
        val input = listOf(av, live, inlineLive, mixedBanner, onlyLiveBanner)

        configure(feedFilter = true, types = "bangumi")
        val keepLive = parse(listOf(av, live, inlineLive))
        assertEquals(3, keepLive.items.size)

        configure(feedFilter = true, types = "live")
        assertEquals(listOf(av, mixedBanner), parse(input).items)
        assertEquals(listOf("static", "inline_pgc"), bannerTypes(mixedBanner))
        assertEquals(HookStatus.Active(1), status(Features.FEED_FILTER))
    }

    @Test
    fun cheeseKindDropsCheeseCardsByGotoOrUri() {
        val av = card(uri = "bilibili://video/100")
        val cheese = listOf(
            card(cardGoto = "ketang"),
            card(cardGoto = "cheese"),
            card(cardGoto = "ogv_cheese"),
            card(cardGoto = "av", goTo = "pugv"),
            card(uri = "https://www.bilibili.com/cheese/play/ep1"),
            card(uri = "bilibili://cheese/123"),
            card(uri = "bilibili://pugv/456"),
        )
        val input = listOf(av) + cheese
        configure(feedFilter = true, types = "live")
        assertSame(input, parse(input).items)

        configure(feedFilter = true, types = "cheese")
        assertEquals(listOf(av), parse(input).items)
    }

    @Test
    fun bangumiKindDropsBangumiCardsAndStripsInlinePgcBanners() {
        val av = card()
        val bangumiCards = listOf(
            card(cardGoto = "bangumi"),
            card(cardGoto = "bangumi_rcmd"),
            card(cardGoto = "pgc"),
            card(cardGoto = "ogv"),
            card(cardGoto = "av", goTo = "inline_pgc"),
            card(cardType = "ogv_small_cover", cardGoto = "av"),
        )
        val mixedBanner = banner("static", "inline_pgc", "inline_av", cardType = "banner_single_v8")
        val onlyPgcBanner = banner("inline_pgc")
        val input = listOf(av) + bangumiCards + listOf(mixedBanner, onlyPgcBanner)

        configure(feedFilter = true, types = "live")
        val withoutBangumiFilter = parse(listOf(av) + bangumiCards)
        assertEquals(1 + bangumiCards.size, withoutBangumiFilter.items.size)

        configure(feedFilter = true, types = "bangumi")
        assertEquals(listOf(av, mixedBanner), parse(input).items)
        assertEquals(listOf("static", "inline_av"), bannerTypes(mixedBanner))
    }

    @Test
    fun verticalKindDropsVerticalCardsAndKeepsStandardVideos() {
        val av = card(cardType = "small_cover_v9", cardGoto = "av")
        val verticals = listOf(
            card(cardGoto = "vertical_av"),
            card(cardGoto = "story"),
            card(cardGoto = "av", goTo = "ai_story"),
            card(cardType = "vertical_small_cover", cardGoto = "av"),
        )
        val input = listOf(av) + verticals
        configure(feedFilter = true, types = "large")
        assertSame(input, parse(input).items)

        configure(feedFilter = true, types = "vertical")
        assertEquals(listOf(av), parse(input).items)
    }

    @Test
    fun largeKindDropsDoubleColumnLargeCardsButKeepsSingleColumnLargeCards() {
        val smallCover = card(cardType = "small_cover_v2")
        val singleLarge = card(cardType = "large_cover_single_v9")
        val singleV8 = card(cardType = "large_cover_single_v8")
        val largeCards = listOf(
            card(cardType = "large_cover_v7"),
            card(cardType = "large_cover_v8"),
            card(cardType = "large_cover_v9"),
            card(cardType = "notify_tunnel_large_v1"),
        )
        val input = listOf(smallCover, singleLarge, singleV8) + largeCards
        configure(feedFilter = true, types = "vertical")
        assertSame(input, parse(input).items)

        configure(feedFilter = true, types = "large")
        assertEquals(listOf(smallCover, singleLarge, singleV8), parse(input).items)
    }

    @Test
    fun emptySelectionOrEmptyKeywordsProceedsWithSameListAndZeroHits() {
        val items = listOf(card(cardGoto = "live", title = "带货"), PlainItem(), null)
        configure(feedFilter = true, feedKeyword = true, types = "", keywords = "")
        assertSame(items, parse(items).items)
        assertEquals(HookStatus.Active(0), status(Features.FEED_FILTER))
        assertEquals(HookStatus.Active(0), status(Features.FEED_KEYWORD))
    }

    @Test
    fun keywordFilterMatchesCaseInsensitiveSubstringsAndRegexesAndKeepsNullOrPlainItems() {
        val keep = card(title = "深度科普：芯片架构")
        val nullTitle = card(title = null)
        val plain = PlainItem()
        val hitKeyword = card(title = "限时 SponSor 推荐")
        val hitRegex = card(title = "震惊！UC体标题")
        val input = listOf(keep, nullTitle, plain, null, hitKeyword, hitRegex)

        configure(feedKeyword = true, keywords = "sponsor\n/震惊.*体/\n/[/")
        assertEquals(listOf(keep, nullTitle, plain, null), parse(input).items)
        assertEquals(HookStatus.Active(1), status(Features.FEED_KEYWORD))
    }

    @Test
    fun feedAdFeedFilterAndFeedKeywordComposeAndIsolateFailures() {
        val keep = card(title = "正常编程视频")
        val ad = AdCard("cm_v2", "av", "av", null)
        val live = card(cardGoto = "live", title = "游戏直播间")
        val keywordHit = card(title = "不想看的标题词")
        val plain = PlainItem()
        val input = listOf(keep, ad, live, keywordHit, plain)

        configure(feedAd = true, feedFilter = true, feedKeyword = true, types = "live", keywords = "不想看")
        assertEquals(listOf(keep, plain), parse(input).items)
        assertEquals(HookStatus.Active(1), status(Features.FEED_AD))
        assertEquals(HookStatus.Active(1), status(Features.FEED_FILTER))
        assertEquals(HookStatus.Active(1), status(Features.FEED_KEYWORD))

        configure(feedAd = true, feedFilter = false, feedKeyword = true, types = "live", keywords = "不想看")
        assertEquals(listOf(keep, live, plain), parse(input).items)

        val isolated = AdapterRig(registry = Features.all)
        val isolatedPoints = isolated.methodPoints().also { it.scanAll(testLoader) }
        isolated.config.reload(
            flags(
                booleans = mapOf(
                    Features.FEED_AD to true,
                    Features.FEED_FILTER to true,
                    Features.FEED_KEYWORD to true,
                ),
                strings = mapOf("feed_filter_types" to "live", "feed_filter_keywords" to "不想看"),
            ),
        )
        val ref = isolated.router.methodTargets.single { it.name == "<init>" }
        val loader = HidingLoader(setOf("com.bilibili.adcommon.data.IAdInfo"))
        val outcome = isolated.router.decide(ref, Call(listOf(input, config, interest), Void.TYPE, listOf(List::class.java, n120::class.java, InterestChoose::class.java), loader))
        assertTrue(outcome is Outcome.Rewrite)
        assertEquals(listOf(keep, ad, plain), (outcome as Outcome.Rewrite).args[0])
        val statuses = isolated.router.featureStatuses(isolatedPoints.statuses()).associate { it.key to it.status }
        assertTrue(statuses[Features.FEED_AD] is HookStatus.Failed)
        assertEquals(HookStatus.Active(1), statuses[Features.FEED_FILTER])
        assertEquals(HookStatus.Active(1), statuses[Features.FEED_KEYWORD])
    }
}
