package io.github.bilienhancer.hook

import com.bilibili.adcommon.data.AdInfo
import com.bilibili.pegasus.data.base.PegasusResponse
import com.bilibili.pegasus.data.interestchoose.InterestChoose
import io.github.bilienhancer.core.Call
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Locations
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.Outcome
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.Rule
import io.github.bilienhancer.core.foundAt
import io.github.bilienhancer.fakehost.feed.AdCard
import io.github.bilienhancer.fakehost.feed.BannerCard
import io.github.bilienhancer.fakehost.feed.BannerItem
import io.github.bilienhancer.fakehost.feed.FeedCard
import io.github.bilienhancer.fakehost.feed.PlainItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import n120
import org.junit.Test

class FeedAdTest {
    private val rig = AdapterRig(registry = Features.all).also { it.enable(Features.FEED_AD) }
    private val points = rig.methodPoints().also { it.scanAll() }
    private val constructor = PegasusResponse::class.java.getConstructor(List::class.java, n120::class.java, InterestChoose::class.java)
    private val config = n120()
    private val interest = InterestChoose()

    private fun parse(items: List<Any?>): PegasusResponse = rig.xposed.call(constructor, null, items, config, interest) as PegasusResponse

    private fun status() = rig.router.featureStatuses(points.statuses()).first { it.key == Features.FEED_AD }.status

    private fun organic(goto: String = "av") = FeedCard("small_cover_v9", goto, goto, AdInfo(false, false))

    private fun banner(vararg types: String, card: String = "banner_v8") =
        BannerCard(card, types.mapIndexed { index, type -> BannerItem(type, index.toLong()) }, null)

    private fun types(card: BannerCard) = card.items().map { it.type() }

    @Test
    fun theFeedAdFeatureIsOffByDefaultAndHooksTheThreeArgumentConstructor() {
        val feature = Features.byKey(Features.FEED_AD)!!
        assertFalse(feature.defaultOn)
        assertEquals(
            "com.bilibili.pegasus.data.base.PegasusResponse.<init>(java.util.List,n120,com.bilibili.pegasus.data.interestchoose.InterestChoose)",
            (feature.rules.single() as Rule.Method).point,
        )
        assertEquals(PointStatus.Installed(Locator.NAME), points.single { it.id == (feature.rules.single() as Rule.Method).point }.status)
    }

    @Test
    fun anItemThatIsAnAdInfoIsDroppedWhateverItsGotoAndEveryOtherItemStays() {
        val video = organic()
        val live = organic("live")
        val ad = AdCard("cm_single_v9", "av", "av", null)
        val plain = PlainItem()
        val made = parse(listOf(video, ad, live, plain))
        assertEquals(listOf(video, live, plain), made.items)
        assertSame(config, made.config)
        assertSame(interest, made.interestChoose)
        assertEquals(HookStatus.Active(1), status())
    }

    @Test
    fun aStaticFieldSerializedAsIsAdIsNotReadAsTheCardsFlag() {
        val keep = organic()
        assertEquals(listOf(keep), parse(listOf(keep)).items)
        assertEquals(HookStatus.Active(0), status())
    }

    @Test
    fun aCardWhoseCardGotoOrGotoStartsWithAdIsDropped() {
        val keep = organic()
        val adAv = FeedCard("small_cover_v9", "ad_av", "av", null)
        val adWeb = FeedCard("small_cover_v9", "av", "ad_web_s", null)
        val adInline = FeedCard("large_cover_v9", "ad_inline_live", "ad_inline_live", null)
        assertEquals(listOf(keep), parse(listOf(adAv, keep, adWeb, adInline)).items)
    }

    @Test
    fun anAvAdGotoIsDroppedAlthoughItDoesNotStartWithAd() {
        val keep = organic()
        assertEquals(listOf(keep), parse(listOf(FeedCard("small_cover_v9", "av", "av_ad", null), keep)).items)
    }

    @Test
    fun aCardWhoseAdInfoIsAdIsDroppedButOneThatIsOnlyAnAdLocationStays() {
        val naturalAd = FeedCard("small_cover_v9", "av", "av", AdInfo(true, false))
        val adSlotWithOrganicContent = FeedCard("small_cover_v9", "av", "av", AdInfo(false, true))
        val noAdInfo = organic()
        assertEquals(listOf(adSlotWithOrganicContent, noAdInfo), parse(listOf(naturalAd, adSlotWithOrganicContent, noAdInfo)).items)
    }

    @Test
    fun gotosThatOnlyContainAdOrStartWithAnotherLetterStay() {
        val kept = listOf("bangumi", "article_s", "live", "game", "badge", "av", "cheese").map { organic(it) } + FeedCard("small_cover_v9", null, null, null)
        assertEquals(kept, parse(kept).items)
    }

    @Test
    fun aListWithNothingToDropReachesTheHostConstructorAsTheSameList() {
        val items = listOf(organic(), organic("live"), PlainItem(), null)
        assertSame(items, parse(items).items)
        assertSame(emptyList<Any?>(), parse(emptyList()).items)
        assertEquals(HookStatus.Active(0), status())
    }

    @Test
    fun theOrderOfTheKeptItemsIsTheOrderTheyCameIn() {
        val a = organic()
        val b = organic("live")
        val c = organic("bangumi")
        val made = parse(listOf(a, AdCard("cm_v2", "av", "av", null), b, FeedCard("x", "ad_av", null, null), c))
        assertEquals(listOf(a, b, c), made.items)
    }

    @Test
    fun adBannersAreTakenOutOfABannerCardAndTheOtherBannersStayInOrder() {
        val card = banner("ad", "static", "ad_inline", "inline_av", "ad_inline_live", "inline_pgc", "inline_live", "ad_compose")
        val made = parse(listOf(card))
        assertEquals(listOf(card), made.items)
        assertEquals(listOf("static", "inline_av", "inline_pgc", "inline_live"), types(card))
        assertEquals(HookStatus.Active(1), status())
    }

    @Test
    fun theSingleBannerCardLosesItsAdBannersToo() {
        val card = banner("static", "ad_inline_av", card = "banner_single_v8")
        parse(listOf(card))
        assertEquals(listOf("static"), types(card))
    }

    @Test
    fun aBannerCardLeftWithNoBannerIsDroppedAndNeverLeftEmpty() {
        val keep = organic()
        val onlyAds = banner("ad", "ad_inline")
        val single = banner("ad_inline_live", card = "banner_single_v8")
        assertEquals(listOf(keep), parse(listOf(onlyAds, keep, single)).items)
    }

    @Test
    fun aBannerCardWithNoAdBannerIsTheSameCardWithTheSameList() {
        val card = banner("static", "inline_av")
        val list = card.items()
        val items = listOf(card)
        assertSame(items, parse(items).items)
        assertSame(list, card.items())
    }

    @Test
    fun aBannerCardWithoutABannerListIsLeftAlone() {
        val card = BannerCard("banner_v8", null, null)
        val items = listOf(card)
        assertSame(items, parse(items).items)
    }

    @Test
    fun aBannerCardThatIsAnAdItselfIsDroppedWhole() {
        val card = BannerCard("banner_v8", listOf(BannerItem("static", 1)), AdInfo(true, false))
        assertEquals(emptyList<Any?>(), parse(listOf(card)).items)
    }

    @Test
    fun aCardOfABannerTypeWithoutABannerListFailsTheFeatureAndTheFeedGoesOn() {
        val look = FeedCard("banner_v8", "banner", "banner", null)
        val items = listOf(look)
        assertSame(items, parse(items).items)
        assertEquals(HookStatus.Failed("IllegalStateException: io.github.bilienhancer.fakehost.feed.FeedCard has no field serialized as banner_item"), status())
    }

    @Test
    fun aDisabledFeatureLeavesTheFeedAsItCame() {
        rig.disable(Features.FEED_AD)
        val items = listOf(AdCard("cm_v2", "ad_av", "ad_av", AdInfo(true, false)), banner("ad"))
        assertSame(items, parse(items).items)
        rig.enable(Features.FEED_AD)
        assertEquals(emptyList<Any?>(), parse(items).items)
    }

    @Test
    fun aBannerItemWithoutATypeFailsTheFeatureAndTheOriginalFeedGoesOn() {
        @Suppress("UNCHECKED_CAST")
        val card = BannerCard("banner_v8", listOf(Any()) as List<BannerItem>, null)
        val ad = AdCard("cm_v2", "av", "av", null)
        val items = listOf(ad, card)
        assertSame(items, parse(items).items)
        val failed = status()
        assertTrue(failed.toString(), failed is HookStatus.Failed && "java.lang.Object has no field serialized as type" in failed.error)
        assertSame(items, parse(items).items)
    }

    @Test
    fun aHostWithoutTheAdInfoInterfaceFailsTheFeatureAndTheOriginalFeedGoesOn() {
        val blind = AdapterRig(registry = Features.all).also { it.enable(Features.FEED_AD) }
        val blindPoints = blind.methodPoints()
        blindPoints.scanAll(testLoader)
        val ref = blind.router.methodTargets.single { it.name == "<init>" }
        val loader = HidingLoader(setOf("com.bilibili.adcommon.data.IAdInfo"))
        val items = listOf(AdCard("cm_v2", "av", "av", null))
        val outcome = blind.router.decide(ref, Call(listOf(items, null, null), Void.TYPE, emptyList(), loader))
        assertEquals(Outcome.Proceed, outcome)
        val failed = blind.router.featureStatuses(blindPoints.statuses()).first { it.key == Features.FEED_AD }.status
        assertTrue(failed.toString(), failed is HookStatus.Failed && "ClassNotFoundException" in failed.error)
    }

    @Test
    fun theConstructorNamesAClassTheRootPackageHoldsAndAHostThatRenamedItIsFoundByFingerprint() {
        val fresh = AdapterRig(registry = Features.all)
        val ref = fresh.router.methodTargets.single { it.name == "<init>" }
        fun point() = MethodPoint(ref, fresh.xposed, fresh.router, fresh.log)
        val renamedAway = point().also { it.scan(HidingLoader(setOf("n120"))) }
        assertEquals(PointStatus.NotFound("class n120"), renamedAway.status)
        val locations = Locations(
            "/host/base.apk", "/module/base.apk",
            mapOf(ref.id to foundAt("Lcom/bilibili/pegasus/data/base/PegasusResponse;-><init>(Ljava/util/List;Ln120;Lcom/bilibili/pegasus/data/interestchoose/InterestChoose;)V")),
        )
        val found = point().also { it.scan(testLoader, locations, simulateRename = true) }
        assertEquals(PointStatus.Installed(Locator.FINGERPRINT), found.status)
    }
}
