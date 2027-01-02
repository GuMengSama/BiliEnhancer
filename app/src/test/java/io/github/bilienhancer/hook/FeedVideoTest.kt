package io.github.bilienhancer.hook

import com.bilibili.adcommon.data.AdInfo
import com.bilibili.pegasus.data.base.PegasusResponse
import com.bilibili.pegasus.data.interestchoose.InterestChoose
import com.google.gson.annotations.SerializedName
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.OriginalVideoCard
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

    /** As 9.25.0 parses a portrait video: only the target says vertical, and the count carries a spoken label. */
    private class Portrait(
        aid: Long,
        @field:SerializedName("cover_left_icon_1") val icon: Int,
        @field:SerializedName("cover_left_text_1") val count: String,
        @field:SerializedName("cover_left_1_content_description") val spoken: String? = null,
        @field:SerializedName("cover_left_icon_2") val secondIcon: Int = 3,
        @field:SerializedName("cover_left_text_2") val secondCount: String = "144",
    ) : FeedCard("small_cover_v2", "av", "vertical_av", null, null, "bilibili://story/$aid")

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

    private fun keptByViews(vararg cards: Portrait): List<Any?> {
        rig.config.reload(flags(booleans = mapOf(Features.FEED_VIDEO to true), strings = mapOf("feed_video_views" to "1000000")))
        return parse(cards.toList())
    }

    private class MaterialCard(
        aid: Long,
        @field:SerializedName("material_id") val material: Long = 4235383,
        goto: String = "av",
        ad: AdInfo? = null,
    ) : FeedCard("small_cover_v2", goto, "av", ad, "文艺工作者就是要有文化啊！", "bilibili://video/$aid") {
        @field:SerializedName("cover") val image = "https://i0.hdslb.com/bfs/legacy/card.png"
        @field:SerializedName("talk_back") val spoken = "视频,文艺工作者就是要有文化啊！,23.7万观看,"
    }

    @Test
    fun onlyMarkedVideosUsePublicDetailsAndDuplicatesShareOneLookup() {
        val first = MaterialCard(42)
        val second = MaterialCard(42)
        val others = listOf(MaterialCard(1, 0), MaterialCard(2, -1), MaterialCard(3, goto = "ad_av"),
            MaterialCard(4, ad = AdInfo(true, false)), MaterialCard(0), MaterialCard(5, goto = "live"))
        val input = others + listOf(first, second, null)
        var requests = 0
        val original = OriginalVideoCard("杨澜对话张新成", "https://i0.hdslb.com/bfs/archive/show.jpg")
        RecommendationHost.lookup = { queries, _ ->
            requests++
            assertEquals(setOf(Video(42)), queries)
            mapOf(Video(42) to RecommendationDetails(null, 42, original))
        }
        rig.config.reload(flags())
        assertSame(input, parse(input))
        rig.config.reload(flags(Features.FEED_ORIGINAL to true))
        parse(others)
        assertEquals(0, requests)
        assertSame(input, parse(input))
        assertEquals(1, requests)
        for (card in listOf(first, second)) {
            assertEquals(original.title, card.title)
            assertEquals(original.cover, card.image)
            assertEquals("视频,杨澜对话张新成,23.7万观看,", card.spoken)
            assertEquals("bilibili://video/42", card.uri)
        }
        for (card in others) assertEquals("文艺工作者就是要有文化啊！", card.title)
    }

    @Test
    fun keywordsSeeRestoredTitleAndMissingDetailsLeaveCardsAlone() {
        val keep = MaterialCard(1)
        val missing = MaterialCard(2)
        val blocked = MaterialCard(3)
        RecommendationHost.lookup = { _, _ ->
            mapOf(Video(1) to RecommendationDetails(null, 1),
                Video(3) to RecommendationDetails(null, 3, OriginalVideoCard("杨澜对话张新成", "https://i0.hdslb.com/bfs/archive/show.jpg")))
        }
        rig.config.reload(flags(
            booleans = mapOf(Features.FEED_ORIGINAL to true, Features.FEED_KEYWORD to true),
            strings = mapOf("feed_filter_keywords" to "杨澜"),
        ))
        assertEquals(listOf(keep, missing), parse(listOf(keep, missing, blocked)))
        for (card in listOf(keep, missing)) {
            assertEquals("文艺工作者就是要有文化啊！", card.title)
            assertEquals("https://i0.hdslb.com/bfs/legacy/card.png", card.image)
        }
    }

    @Test
    fun playIconsMarkPlayCountInEitherSlot() {
        for (icon in listOf(1, 32, 40, 41, 42)) {
            val popular = Portrait(2, icon, "100万")
            val second = Portrait(3, 3, "12", secondIcon = icon, secondCount = "1万")
            assertEquals("icon $icon", listOf(popular), keptByViews(Portrait(1, icon, "2万"), popular, second))
        }
    }

    @Test
    fun spokenLabelMarksPlayCountWhenTheIconDoesNotSay() {
        for (icon in listOf(0, 43, 99)) {
            val popular = Portrait(2, icon, "100万", "100万观看")
            assertEquals("icon $icon", listOf(popular), keptByViews(Portrait(1, icon, "2万", "2万观看"), popular))
        }
    }

    @Test
    fun otherNumbersOnPortraitCardsAreNotPlayCounts() {
        val cards = arrayOf(
            Portrait(1, 43, "2万"),
            Portrait(2, 43, "123", "123分钟观看"),
            Portrait(3, 33, "123", "123观看"),
            Portrait(4, 3, "144", "144弹幕"),
            Portrait(5, 40, "-", "-观看"),
            Portrait(6, 2, "500", "500观看", secondIcon = 1, secondCount = "200万"),
        )
        assertEquals(cards.toList(), keptByViews(*cards))
    }

    @Test
    fun promotedVideosFollowTheSameConditions() {
        class Promoted(cardGoto: String, goto: String, val id: Long, @field:SerializedName("cover_left_text_1") val count: String, info: AdInfo? = null) :
            FeedCard("cm_v2", cardGoto, goto, info, null, "bilibili://video/$id") {
            @field:SerializedName("cover_left_icon_1") val icon = 1
        }
        val popular = Promoted("ad_av", "av", 4, "1078.6万")
        val live = Promoted("ad_live_v2", "live", 5, "1588")
        val episode = Promoted("ad_ogv", "ad_ogv", 6, "2万")
        rig.config.reload(flags(booleans = mapOf(Features.FEED_VIDEO to true), strings = mapOf("feed_video_views" to "1000000")))
        assertEquals(listOf(popular, live, episode), parse(listOf(
            Promoted("ad_av", "vertical_av", 1, "1829"), Promoted("ad_inline_av", "av", 2, "7341"),
            Promoted("av", "av", 3, "2万", AdInfo(true, false)), popular, live, episode,
        )))
    }

    @Test
    fun skipsEpisodesAndUsesStoryIdWhenParamIsZero() {
        val episode = FeedCard("ogv_small_cover", "av", "av", null, null, "bilibili://video/3")
        val story = object : FeedCard("small_cover_v9", "story", "story", null, null, "bilibili://story/42?from=feed") {
            @field:SerializedName("param") val param = "0"
        }
        rig.config.reload(flags(booleans = mapOf(Features.FEED_VIDEO to true), strings = mapOf("feed_video_days" to "7")))
        RecommendationHost.lookup = { queries, _ ->
            assertEquals(setOf(Video(42)), queries)
            mapOf(Video(42) to RecommendationDetails(null, 1))
        }
        assertEquals(listOf(episode), parse(listOf(story, episode)))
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
