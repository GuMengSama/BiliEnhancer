package io.github.bilienhancer.core

import io.github.bilienhancer.core.RecommendationQuery.Detail
import io.github.bilienhancer.core.RecommendationQuery.Video
import io.github.bilienhancer.core.RecommendationQuery.Uploader
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class RecommendationFilterTest : ViewuniteTest() {
    private val config = Config(Features.all)
    private val original = RecommendationHost.lookup

    @After
    fun reset() {
        RecommendationHost.lookup = original
        config.reload(flags())
    }

    @Test
    fun separateSettingsDefaultOffAndValidateBothEditors() {
        for (feature in listOf(feedVideo, relateVideo)) {
            assertSame(feature, Features.byKey(feature.key))
            assertFalse(feature.defaultOn)
            assertEquals(4, feature.allSettings.size)
            for (setting in feature.allSettings.filterIsInstance<TextSetting>()) {
                for (preset in setting.presets) assertEquals(preset.key, setting.accept(preset.key))
                assertEquals("", setting.accept(" "))
                for (invalid in listOf("-1", "0.5", "9-5", "1-", "1-2-3", "1e9", "9223372036854775808")) {
                    assertNull(invalid, Write.parse(Features.all, setting.key, invalid))
                }
            }
        }
        assertNull(Write.parse(Features.all, "feed_video_days", "0"))
        assertEquals(Write.Text("feed_video_views", ""), Write.parse(Features.all, "feed_video_views", "0"))
        assertEquals(Write.Text("feed_video_duration", "60-120"), Write.parse(Features.all, "feed_video_duration", " 60 - 120 "))
        assertNull(Write.parse(Features.all, "relate_video_level", 7))
    }

    @Test
    fun inclusiveRangesAndRollingDaysSkipUnknownFieldsAndLookupOnlySurvivors() {
        val settings = RecommendationSettings("test")
        assertNull(settings.filter())
        settings.duration.value = "60-600"
        settings.views.value = "10000"
        settings.level.value = 4
        settings.days.value = "7"
        val now = 1_800_000_000L
        val since = now - 7 * 86400
        var calls = 0
        RecommendationHost.lookup = { queries, firstPage ->
            calls++
            assertFalse(firstPage)
            assertEquals(setOf(1L, 2L, 3L, 4L, 5L).map(::Detail).toSet(), queries)
            mapOf(
                Detail(1) to RecommendationDetails(4, since),
                Detail(2) to RecommendationDetails(3, now),
                Detail(3) to RecommendationDetails(null, since - 1),
                Detail(4) to RecommendationDetails(null, null),
            )
        }
        val cards = listOf(
            RecommendedVideo(1, 60, 10000), RecommendedVideo(2, 600, 10001), RecommendedVideo(3, null, null),
            RecommendedVideo(4, 600, null), RecommendedVideo(5, null, Long.MAX_VALUE), RecommendedVideo(2, null, null),
            RecommendedVideo(6, 59, 10000), RecommendedVideo(7, 601, null), RecommendedVideo(8, 100, 9999),
            RecommendedVideo(null, null, null),
        )
        assertEquals(setOf(1, 2, 5, 6, 7, 8), settings.filter()!!.blocked(cards.indices.associateWith { cards[it] }, now))
        assertEquals(1, calls)
    }

    @Test
    fun displayNumbersAndClocks() {
        for ((value, raw) in listOf(0L to "0", 12000L to "1.2万", 31000L to "3.1萬次播放", 120000000L to "1.2亿",
            263300L to "263.3K", 13700000L to "13.7M", 4294967296L to "4294967296", 1100000000L to "1.1B+")) {
            assertEquals(raw, value, displayedViews(raw))
        }
        for (invalid in listOf("", "1:23", "10万点赞", "3.5", "-1", "观看", "999999999999999亿")) assertNull(displayedViews(invalid))
        assertEquals(3909L, displayedDuration("1:05:09"))
        assertNull(displayedDuration("1:60"))
        assertNull(displayedDuration("00:00"))
    }

    @Test
    fun capturedFeedUsesExactCountsAndKeepsOtherBytes() {
        val bytes = fixture("bilibili.app.viewunite.v1.View_RelatesFeed", "ad-video-2.bin")
        val counts = BlockCounts()
        val router = Router(listOf(relateVideo), config, RecordingLogger(), counts = counts)
        fun run() = router.applyMoss(route("RelatesFeed"), bytes)
        RecommendationHost.lookup = { _, _ -> error("local only") }
        config.reload(flags(booleans = mapOf(Features.FEED_VIDEO to true), strings = mapOf("feed_video_views" to "263334")))
        assertSame(bytes, run())
        config.reload(flags(Features.RELATE_VIDEO to true))
        assertSame(bytes, run())
        config.reload(flags(booleans = mapOf(Features.RELATE_VIDEO to true), strings = mapOf("relate_video_views" to "263334-263334")))
        val expected = ProtoMessage.edit(bytes) { page ->
            page.removeIf(1) { it.varint(1) == 1L && it.message(12)?.varint(12) != 115506451322915L }
        }
        assertArrayEquals(expected, run())
        assertEquals(9L, counts[Features.RELATE_VIDEO])
    }

    @Test
    fun detailAndAsyncUseOneLookupPerReplyAndLeaveThePlayingVideoAlone() {
        val videos = module(relatedRecommend) {
            message(22) {
                message(1, relateCard(1, 100))
                message(1, relateCard(6, 101))
                message(1, relateCard(1, 102))
            }
        }
        val view = viewReply(tabModule(1, videos, videos)) + proto { message(2) { varint(1, 100) } }
        val async = proto { message(2) { message(1, videos) } }
        var calls = 0
        RecommendationHost.lookup = { queries, firstPage ->
            calls++
            assertEquals(calls == 1, firstPage)
            assertEquals(setOf(100L, 102L).map(::Detail).toSet(), queries)
            mapOf(Detail(100) to RecommendationDetails(0, null), Detail(102) to RecommendationDetails(null, System.currentTimeMillis() / 1000))
        }
        config.reload(flags(ints = mapOf("relate_video_level" to 2), strings = mapOf("relate_video_days" to "1")))
        val result = ProtoMessage.parse(edit(relateVideo, "View")(view))
        assertEquals(100L, result.message(2)?.varint(1))
        val asyncResult = ProtoMessage.parse(edit(relateVideo, "AIRelateAsync")(async))
        val lists = viewRelates(result) + asyncRelates(asyncResult)
        assertEquals(3, lists.size)
        for (list in lists) {
            val cards = mutableListOf<ProtoMessage>()
            list.forEach { cards.add(it) }
            assertEquals(listOf("6:101", "1:102"), labels(cards))
        }
        assertEquals(2, calls)
        assertEquals(setOf("View", "RelatesFeed", "AIRelateAsync"), relateVideo.rules.map { it.route.substringAfterLast('/') }.toSet())
    }

    @Test
    fun aiUsesBasicInfoWhenItsAidIsZeroAndLevelQueriesShareTheAuthor() {
        val page = proto {
            for (id in 10L..11L) message(1) {
                varint(1, 7)
                message(9) { varint(1, 0) }
                message(12) { varint(12, id); message(11) { varint(12, 42) } }
            }
        }
        val filter = edit(relateVideo, "RelatesFeed")
        config.reload(flags(strings = mapOf("relate_video_days" to "7")))
        RecommendationHost.lookup = { queries, _ ->
            assertEquals(setOf(Video(10), Video(11)), queries)
            queries.associateWith { RecommendationDetails(null, 1) }
        }
        assertArrayEquals(byteArrayOf(), filter(page))
        config.reload(flags(ints = mapOf("relate_video_level" to 3)))
        RecommendationHost.lookup = { queries, _ ->
            assertEquals(setOf(Uploader(42)), queries)
            mapOf(Uploader(42) to RecommendationDetails(2, null))
        }
        assertArrayEquals(byteArrayOf(), filter(page))
    }

    @Test
    fun stalePageFinishingAfterANewViewCannotConsumeItsStubQuota() {
        val page = proto {
            message(1, relateCard(1, 1))
            message(2) { string(2, "next") }
        }
        config.reload(flags(strings = mapOf("relate_video_days" to "7")))
        var first = true
        RecommendationHost.lookup = { queries, _ ->
            if (first) {
                first = false
                val _ = edit(relateVideo, "View")(byteArrayOf())
            }
            queries.associateWith { RecommendationDetails(null, 1) }
        }
        val filter = edit(relateVideo, "RelatesFeed")
        fun stub() = ProtoMessage.parse(filter(page)).message(1)?.varint(1)
        assertNull(stub())
        repeat(5) { assertEquals(0L, stub()) }
        assertNull(stub())
    }

    @Test
    fun playtimeIsNotViewsAndEmptyPagesKeepPagination() {
        fun av(icon: String) = proto {
            varint(1, 1)
            message(2) {
                varint(1, 120)
                message(4) { message(1) { varint(1, 25); string(4, icon) } }
            }
        }
        val watchTime = av("playtime-square-line@500")
        val views = av("playdata-square-line@500")
        fun page(vararg entries: ByteArray) = proto {
            entries.forEach { message(1, it) }
            message(2) { string(2, "next") }
        }
        config.reload(flags(strings = mapOf("relate_video_views" to "50")))
        val filter = edit(relateVideo, "RelatesFeed")
        assertArrayEquals(page(watchTime), filter(page(views, watchTime)))
        config.reload(flags(strings = mapOf("relate_video_duration" to "0-119")))
        val emptied = ProtoMessage.parse(filter(page(watchTime, views)))
        assertEquals(0L, emptied.message(1)?.varint(1))
        assertEquals("next", emptied.message(2)?.string(2))
    }
}
