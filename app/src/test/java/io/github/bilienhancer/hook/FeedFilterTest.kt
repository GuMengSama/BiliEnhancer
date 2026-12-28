package io.github.bilienhancer.hook

import com.bilibili.adcommon.data.AdInfo
import com.bilibili.pegasus.data.base.PegasusResponse
import com.bilibili.pegasus.data.interestchoose.InterestChoose
import io.github.bilienhancer.core.Call
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.PEGASUS_RESPONSE_CTOR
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
        assertEquals(HookStatus.Active(4), status(Features.FEED_FILTER))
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
    fun bannerKindDropsTheWholeCarouselInBothColumnLayouts() {
        val av = card()
        val doubleColumn = banner("static", "inline_live")
        val singleColumn = banner("static", cardType = "banner_single_v8")
        val input = listOf(doubleColumn, singleColumn, av)

        configure(feedFilter = true, types = "large")
        assertSame(input, parse(input).items)

        configure(feedFilter = true, types = "live,banner")
        assertEquals(listOf(av), parse(input).items)
        assertEquals(HookStatus.Active(2), status(Features.FEED_FILTER))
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
        assertEquals(HookStatus.Active(2), status(Features.FEED_KEYWORD))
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
        val ref = isolated.router.methodTargets.single { it == PEGASUS_RESPONSE_CTOR }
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
