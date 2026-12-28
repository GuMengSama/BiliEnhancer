package io.github.bilienhancer.hook

import com.bilibili.adcommon.data.AdInfo
import com.bilibili.pegasus.data.base.PegasusResponse
import com.bilibili.pegasus.data.interestchoose.InterestChoose
import com.google.gson.annotations.SerializedName
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.RecommendationDetails
import io.github.bilienhancer.core.RecommendationHost
import io.github.bilienhancer.core.flags
import io.github.bilienhancer.fakehost.feed.FeedCard
import io.github.bilienhancer.core.RecommendationQuery.Detail
import io.github.bilienhancer.core.RecommendationQuery.Video
import io.github.bilienhancer.core.RecommendationQuery.Uploader
import n120
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class FeedVideoTest {
    private class Args(@field:SerializedName("aid") val aid: Long, @field:SerializedName("duration") val seconds: Int)
    private class Card(
        aid: Long,
        @field:SerializedName("cover_right_text") val clock: String?,
        @field:SerializedName("cover_left_text_1") val views: String?,
        @field:SerializedName("cover_left_icon_1") val icon: Int = 1,
        goto: String = "av",
    ) : FeedCard("small_cover_v9", goto, goto, null) {
        @field:SerializedName("player_args") val player = Args(aid, 120)
    }

    private val rig = AdapterRig(registry = Features.all)
    private val points = rig.methodPoints().also { it.scanAll() }
    private val constructor = PegasusResponse::class.java.getConstructor(List::class.java, n120::class.java, InterestChoose::class.java)
    private val original = RecommendationHost.lookup

    private fun parse(items: List<Any?>) = (rig.xposed.call(constructor, null, items, n120(), InterestChoose()) as PegasusResponse).items

    @After
    fun reset() {
        rig.config.reload(flags())
        RecommendationHost.lookup = original
    }

    @Test
    fun skipsPromotionsAndUsesStoryIdWhenParamIsZero() {
        val ad = FeedCard("small_cover_v9", "ad_av", "av", null, null, "bilibili://video/1")
        val promoted = FeedCard("small_cover_v9", "av", "av", AdInfo(true, false), null, "bilibili://video/2")
        val episode = FeedCard("ogv_small_cover", "av", "av", null, null, "bilibili://video/3")
        val story = object : FeedCard("small_cover_v9", "story", "story", null, null, "bilibili://story/42?from=feed") {
            @field:SerializedName("param") val param = "0"
        }
        rig.config.reload(flags(booleans = mapOf(Features.FEED_VIDEO to true), strings = mapOf("feed_video_days" to "7")))
        RecommendationHost.lookup = { queries, _ ->
            assertEquals(setOf(Video(42)), queries)
            mapOf(Video(42) to RecommendationDetails(null, 1))
        }
        assertEquals(listOf(ad, promoted, episode), parse(listOf(ad, promoted, story, episode)))
    }

    @Test
    fun sharedUploaderUsesOneLookupAndAmbiguousNumbersAreNotViews() {
        class Up(@field:SerializedName("up_id") val id: Long)
        open class Base : FeedCard("small_cover_v9", "av", "av", null) {
            @field:SerializedName("up_args") val author = Up(123)
            @field:SerializedName("cover_left_text_1") val number = "5"
        }
        class Child : Base()
        val cards = listOf(Child(), Child())
        rig.config.reload(flags(
            booleans = mapOf(Features.FEED_VIDEO to true), ints = mapOf("feed_video_level" to 3),
            strings = mapOf("feed_video_views" to "1000"),
        ))
        var calls = 0
        RecommendationHost.lookup = { queries, _ ->
            calls++
            assertEquals(setOf(Uploader(123)), queries)
            mapOf(Uploader(123) to RecommendationDetails(2, null))
        }
        assertEquals(emptyList<Any>(), parse(cards))
        assertEquals(1, calls)
    }

    @Test
    fun balancingColumnsDoesNotRecheckCardsAfterALateLookup() {
        rig.config.reload(flags(booleans = mapOf(Features.FEED_VIDEO to true), ints = mapOf("feed_video_level" to 4)))
        val card = Card(1, "02:00", "1万")
        var calls = 0
        RecommendationHost.lookup = { queries, firstPage ->
            calls++
            assertEquals(setOf(Detail(1)), queries)
            assertEquals(false, firstPage)
            if (calls == 1) emptyMap() else mapOf(Detail(1) to RecommendationDetails(3, null))
        }
        val first = parse(listOf(card))
        assertEquals(listOf(card), parse(ArrayList(first)))
        assertEquals(1, calls)
        assertEquals(emptyList<Any>(), parse(listOf(Card(1, "02:00", "1万"))))
        assertEquals(2, calls)
    }

    @Test
    fun filtersVideoCardsOnlyAndCountsEachDropOnce() {
        val short = Card(1, "00:59", "1万")
        val lowViews = Card(2, "01:00", "9999", goto = "vertical_av")
        val lowLevel = Card(3, "01:00", "1.2万")
        val old = Card(4, "01:00", "2万")
        val kept = Card(5, null, "1万")
        val time = Card(6, "02:00", "10", icon = 33)
        val live = Card(7, "00:01", "1", goto = "live")
        val unknown = FeedCard("small_cover_v9", "av", "av", null)
        val items = listOf(null, short, lowViews, lowLevel, live, old, time, kept, unknown)
        var calls = 0
        RecommendationHost.lookup = { queries, firstPage ->
            calls++
            assertEquals(false, firstPage)
            assertEquals(setOf(3L, 4L, 5L, 6L).map(::Detail).toSet(), queries)
            mapOf(Detail(3) to RecommendationDetails(2, null), Detail(4) to RecommendationDetails(5, 1))
        }
        rig.config.reload(flags(Features.FEED_VIDEO to true))
        assertSame(items, parse(items))
        rig.config.reload(flags(
            booleans = mapOf(Features.FEED_VIDEO to true),
            ints = mapOf("feed_video_level" to 3),
            strings = mapOf("feed_video_duration" to "60-120", "feed_video_views" to "10000", "feed_video_days" to "7"),
        ))
        assertEquals(listOf(null, live, time, kept, unknown), parse(items))
        assertEquals(1, calls)
        assertEquals(HookStatus.Active(4), rig.router.featureStatuses(points.statuses()).single { it.key == Features.FEED_VIDEO }.status)
        rig.config.reload(flags())
        assertSame(items, parse(items))
    }
}
