package io.github.bilienhancer.hook

import com.bilibili.adcommon.data.AdInfo
import com.bilibili.pegasus.data.base.PegasusResponse
import com.bilibili.pegasus.data.interestchoose.InterestChoose
import io.github.bilienhancer.core.BranchLog
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Trail
import io.github.bilienhancer.fakehost.feed.AdCard
import io.github.bilienhancer.fakehost.feed.BannerCard
import io.github.bilienhancer.fakehost.feed.BannerItem
import io.github.bilienhancer.fakehost.feed.FeedCard
import io.github.bilienhancer.fakehost.feed.PlainItem
import n120
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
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
    fun adPrefixesAndAvAdAreDroppedButLookalikesStayInOrder() {
        val video = organic()
        val badge = organic("badge")
        val adAv = FeedCard("small_cover_v9", "ad_av", "av", null)
        val adWeb = FeedCard("small_cover_v9", "av", "ad_web_s", null)
        val adInline = FeedCard("large_cover_v9", "ad_inline_live", "ad_inline_live", null)
        val avAd = FeedCard("small_cover_v9", "av", "av_ad", null)
        assertEquals(listOf(video, badge), parse(listOf(adAv, video, adWeb, badge, adInline, avAd)).items)
    }

    @Test
    fun aCardWhoseAdInfoIsAdIsDroppedButOneThatIsOnlyAnAdLocationStays() {
        val naturalAd = FeedCard("small_cover_v9", "av", "av", AdInfo(true, false))
        val adSlotWithOrganicContent = FeedCard("small_cover_v9", "av", "av", AdInfo(false, true))
        val noAdInfo = organic()
        assertEquals(listOf(adSlotWithOrganicContent, noAdInfo), parse(listOf(naturalAd, adSlotWithOrganicContent, noAdInfo)).items)
    }

    @Test
    fun adBannersAreTakenOutOfABannerCardAndTheOtherBannersStayInOrder() {
        val card = banner("ad", "static", "ad_inline", "inline_av", "ad_inline_live", "inline_pgc", "inline_live", "ad_compose")
        val made = parse(listOf(card))
        assertEquals(listOf(card), made.items)
        assertEquals(listOf("static", "inline_av", "inline_pgc", "inline_live"), types(card))
        assertEquals(HookStatus.Active(4), status())
    }

    @Test
    fun aBannerCardLeftWithNoBannerIsDroppedAndNeverLeftEmpty() {
        val keep = organic()
        val onlyAds = banner("ad", "ad_inline")
        val single = banner("ad_inline_live", card = "banner_single_v8")
        assertEquals(listOf(keep), parse(listOf(onlyAds, keep, single)).items)
    }

    /** What the notes of one call of the constructor with [items] adds up to. */
    private fun recorded(items: List<Any?>?): Map<EventCode, Long> {
        val notes = BranchLog({ 0 })
        Trail.recorder = notes
        try {
            // The made-up host refuses a missing list itself, after the rule had its turn.
            runCatching { rig.xposed.call(constructor, null, items, config, interest) }
        } finally {
            Trail.recorder = null
        }
        return notes.branches().associate { it.code to it.count }
    }

    @Test
    fun theBranchesOfAListAreCountedApart() {
        assertEquals(mapOf(EventCode.FEED_UNREADABLE to 1L), recorded(null))
        assertEquals(mapOf(EventCode.FEED_EMPTY to 1L), recorded(emptyList()))
        assertEquals(mapOf(EventCode.FEED_CARDS_SEEN to 2L, EventCode.FEED_NO_MATCH to 1L), recorded(listOf(organic(), organic("live"))))
        assertEquals(
            mapOf(EventCode.FEED_CARDS_SEEN to 4L, EventCode.FEED_CARDS_REMOVED to 2L, EventCode.FEED_BANNERS_REMOVED to 1L, EventCode.FEED_REWRITTEN to 1L),
            recorded(listOf(organic(), AdCard("cm_single_v9", "av", "av", null), banner("ad", "static"), banner("ad"))),
        )
    }
}
