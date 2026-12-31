package io.github.bilienhancer.hook

import com.bilibili.adcommon.data.AdInfo
import com.bilibili.okretro.GeneralResponse
import com.bilibili.okretro.ServiceGenerator
import com.bilibili.okretro.call.BiliCall
import com.bilibili.okretro.converter.IParser
import com.bilibili.pegasus.HolderExtra
import com.bilibili.pegasus.HolderStyle
import com.bilibili.pegasus.data.base.PegasusResponse
import com.bilibili.pegasus.data.interestchoose.InterestChoose
import com.bilibili.pegasus.enableWideScreenAdaptV2
import com.google.gson.annotations.SerializedName
import io.github.bilienhancer.core.BranchLog
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Trail
import io.github.bilienhancer.core.flags
import io.github.bilienhancer.core.refillBudgetMs
import io.github.bilienhancer.fakehost.feed.BannerCard
import io.github.bilienhancer.fakehost.feed.BannerItem
import io.github.bilienhancer.fakehost.feed.FeedCard
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import n120
import okhttp3.HttpUrl
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

private typealias FeedCall = BiliCall<GeneralResponse<PegasusResponse>>

private const val FEED = "/x/v2/feed/index"

class FeedRefillTest {
    private open class Card(
        id: String,
        title: String = "video",
        type: String = "small_cover_v2",
        uri: String = "bilibili://video/$id",
    ) : FeedCard(type, "av", "av", null, title, uri) {
        @field:SerializedName("param") val param = id
        private val extra = HolderExtra()
        override fun getExtra() = extra
    }

    private class Wide(id: String, title: String = "video") : Card(id, title, "large_cover_v1") {
        override fun getHolderStyle() = HolderStyle(true, false)
    }

    private class Single(id: String, title: String = "video") : Card(id, title, "large_cover_single_v9") {
        override fun getHolderStyle() = HolderStyle(false, false)
    }

    private class Asked(val count: Int, val args: List<Any?>, val call: FeedCall)

    /** What one request the host made came back as. */
    private class Loaded(val sent: Response<GeneralResponse<PegasusResponse>>, val returned: Any?, val parsed: List<Any?>) {
        val items get() = sent.body()!!.data!!.items
        val ids get() = items.map { (it as Card).param }
    }

    private val constructor = PegasusResponse::class.java.getConstructor(List::class.java, n120::class.java, InterestChoose::class.java)
    private val execute = BiliCall::class.java.getMethod("execute")
    private val parser = object : IParser<GeneralResponse<PegasusResponse>> {
        override fun convert(value: Any) = GeneralResponse<PegasusResponse>()
    }
    private val asked = CopyOnWriteArrayList<Asked>()
    private val answered = CountDownLatch(1)
    private lateinit var loading: FeedCall
    private var supplementFlag = 1
    private var supplementCode = 0
    private var supply: (Asked) -> List<Any?> = { error("no supplement request expected") }
    private var rig = AdapterRig(registry = Features.all)
    private var points = hookAll(testLoader)

    private fun hookAll(loader: ClassLoader): List<MethodPoint> {
        val hooked = rig.methodPoints().also { it.scanAll(loader) }
        BiliCall.around = { call ->
            try {
                rig.xposed.call(execute, call)
            } finally {
                if (asked.any { it.call === call }) answered.countDown()
            }
        }
        ServiceGenerator.server = { _, args ->
            lateinit var request: Asked
            val names = listOf("idx", "pull", "flush", "banner_hash", "window_size_type", "raw_window_size_type", "supplement_action")
            val url = HttpUrl(FEED, names.zip(args.map { it?.toString() }).toMap())
            val call = FeedCall(Request(url)) { reply(parse(supply(request)), supplementCode) }
            val count = Regex("\"count\":(\\d+)").find(args.last() as String)!!.groupValues[1].toInt()
            request = Asked(count, args.toList(), call).also(asked::add)
            call
        }
        return hooked
    }

    private fun parse(items: List<Any?>, flag: Int = supplementFlag) =
        rig.xposed.call(constructor, null, items, n120(flag), InterestChoose()) as PegasusResponse

    private fun reply(page: PegasusResponse, code: Int = 0) =
        Response(GeneralResponse<PegasusResponse>().also { it.code = code; it.data = page })

    private fun load(
        items: List<Any?>,
        path: String = FEED,
        query: Map<String, String> = emptyMap(),
        cancelled: Boolean = false,
    ): Loaded {
        lateinit var sent: Response<GeneralResponse<PegasusResponse>>
        lateinit var parsed: List<Any?>
        val full = mapOf("idx" to "1700", "pull" to "true", "flush" to "1", "window_size_type" to "1", "raw_window_size_type" to "1") + query
        val call = FeedCall(Request(HttpUrl(path, full))) { self ->
            sent = reply(parse(items, flag = 0))
            parsed = sent.body()!!.data!!.items
            if (cancelled) self.cancel()
            loading = self
            sent
        }.setParser(parser)
        val returned = call.execute()
        return Loaded(sent, returned, parsed)
    }

    private fun on(refill: Boolean = true) = rig.config.reload(
        flags(
            booleans = mapOf(Features.FEED_REFILL to refill, Features.FEED_KEYWORD to true),
            strings = mapOf("feed_filter_keywords" to "drop"),
        ),
    )

    private fun videos(vararg ids: String) = ids.map { Card(it) }

    private fun junk(count: Int) = List(count) { Card("junk$it", title = "drop") }

    private val seven = arrayOf("a1", "a2", "a3", "a4", "a5", "a6", "a7")

    /** Ten cards of which the keyword rule drops three. */
    private fun page() = videos(*seven) + junk(3)

    private fun status(key: String) = rig.router.featureStatuses(points.statuses()).single { it.key == key }.status

    @After
    fun reset() {
        BiliCall.around = null
        Trail.recorder = null
        enableWideScreenAdaptV2 = false
        rig.config.reload(flags())
        refillBudgetMs = 2_000
    }

    @Test
    fun asksForTheDroppedCardsWithTheRequestsOwnParametersAndParser() {
        on()
        supply = { videos("n1", "n2", "n3", "n4", "n5") }
        val loaded = load(page())
        assertSame(loaded.sent, loaded.returned)
        assertEquals(listOf(*seven, "n1", "n2", "n3"), loaded.ids)
        val request = asked.single()
        assertEquals(listOf(1700L, true, 1, null, 1, 1, """{"count":5,"biz":"widescreen"}"""), request.args)
        assertSame(parser, request.call.j)
        assertEquals(3, rig.router.ruleReports(points.statuses()).single { it.feature == Features.FEED_REFILL }.counted)
    }

    @Test
    fun replacementsAreFilteredTooAndThenAskedForAgain() {
        on()
        supply = {
            if (asked.size == 1) junk(2) + videos("n1") + junk(2) else junk(1) + videos("n2", "n3", "n4")
        }
        assertEquals(listOf(*seven, "n1", "n2", "n3"), load(page()).ids)
        assertEquals(listOf(5, 4), asked.map { it.count })
    }

    @Test
    fun stopsAfterThreeRequests() {
        on()
        supply = { junk(it.count) }
        assertEquals(listOf(*seven), load(page()).ids)
        assertEquals(listOf(5, 7, 10), asked.map { it.count })
    }

    @Test
    fun aPageWithNothingLeftAsksForTheMostAndTakesWhatWasDropped() {
        on()
        supply = { asking -> List(asking.count) { Card("n$it") } }
        assertEquals(List(10) { "n$it" }, load(junk(10)).ids)
        assertEquals(listOf(20), asked.map { it.count })
    }

    @Test
    fun aHangingRequestIsCancelledAtTheBudgetAndItsLateReplyChangesNothing() {
        on()
        refillBudgetMs = 100
        val release = CountDownLatch(1)
        supply = {
            release.await(10, TimeUnit.SECONDS)
            videos("n1", "n2", "n3")
        }
        val started = System.nanoTime()
        val loaded = load(page())
        assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started) < 5)
        assertTrue(asked.single().call.isCanceled())
        val items = loaded.items
        release.countDown()
        assertTrue(answered.await(10, TimeUnit.SECONDS))
        assertSame(items, loaded.items)
        assertEquals(listOf(*seven), loaded.ids)
    }

    @Test
    fun theBudgetIsSharedByTheRequestsAndWhatArrivedInTimeStays() {
        on()
        refillBudgetMs = 600
        supply = {
            Thread.sleep(400)
            if (asked.size == 1) videos("n1") + junk(4) else videos("n2", "n3")
        }
        assertEquals(listOf(*seven, "n1"), load(page()).ids)
        assertEquals(2, asked.size)
    }

    @Test
    fun neverShowsACardThePageAlreadyHas() {
        on()
        val byAddress = Card("0", uri = "bilibili://live/7")
        supply = {
            if (asked.size == 1) {
                listOf(Card("a1"), Card("n1"), Card("n1"), Card("0", uri = "bilibili://live/7"), Card("0", uri = "bilibili://live/8"))
            } else {
                videos("n2")
            }
        }
        val loaded = load(videos("a1", "a2", "a3", "a4", "a5", "a6") + byAddress + junk(3))
        assertEquals(listOf("a1", "a2", "a3", "a4", "a5", "a6", "0", "n1", "0", "n2"), loaded.ids)
        assertEquals("bilibili://live/8", (loaded.items[8] as Card).uri)
    }

    @Test
    fun aReplyThatIsNotASuccessfulSupplementIsNotUsed() {
        on()
        supply = { videos("n1", "n2", "n3") }
        supplementFlag = 0
        assertEquals(listOf(*seven), load(page()).ids)
        supplementFlag = 1
        supplementCode = -400
        assertEquals(listOf(*seven), load(page()).ids)
        assertEquals(2, asked.size)
    }

    @Test
    fun otherRequestsAndTheHostsOwnSupplementRequestsAreLeftAlone() {
        on()
        for (loaded in listOf(
            load(page(), path = "/x/v2/feed/index/story"),
            load(page(), query = mapOf("supplement_action" to """{"count":1,"biz":"widescreen"}""")),
            load(page(), cancelled = true),
        )) {
            assertSame(loaded.parsed, loaded.items)
            assertEquals(listOf(*seven), loaded.ids)
        }
        assertEquals(0, asked.size)
    }

    @Test
    fun doesNothingWhenOffOrWhenNothingWasDropped() {
        on(refill = false)
        val off = load(page())
        assertSame(off.sent, off.returned)
        assertSame(off.parsed, off.items)
        assertEquals(listOf(*seven), off.ids)
        on()
        val whole = load(videos(*seven))
        assertSame(whole.sent, whole.returned)
        assertSame(whole.parsed, whole.items)
        assertEquals(0, asked.size)
    }

    @Test
    fun aFailedRequestKeepsThePageAndTheFeature() {
        on()
        supply = { throw IOException("offline") }
        assertEquals(listOf(*seven), load(page()).ids)
        assertEquals(1, asked.size)
        assertTrue(status(Features.FEED_REFILL) is HookStatus.Active)
    }

    @Test
    fun aMissingHostClassFailsThisFeatureOnly() {
        rig = AdapterRig(registry = Features.all)
        points = hookAll(HidingLoader(setOf("com.bilibili.pegasus.request.ApiManagerKt\$cacheIndexFeed\$job\$1")))
        on()
        val loaded = load(page())
        assertSame(loaded.sent, loaded.returned)
        assertEquals(listOf(*seven), loaded.ids)
        assertTrue(status(Features.FEED_REFILL) is HookStatus.Failed)
        assertTrue(status(Features.FEED_KEYWORD) is HookStatus.Active)
    }

    @Test
    fun everyRowOfSmallCardsEndsUpFull() {
        on()
        supply = { asking -> listOf(Wide("big")) + List(asking.count) { Card("n${it + 1}") } }
        val items = videos("s1", "s2", "s3") + Wide("w") + videos("s4", "s5") + junk(2)
        val expected = mapOf(
            "1" to listOf("s1", "s2", "s3", "n1", "w", "s4", "s5", "n2", "n3"),
            "2" to listOf("s1", "s2", "s3", "w", "s4", "s5", "n1", "n2", "n3", "n4"),
            "3" to listOf("s1", "s2", "s3", "n1", "w", "s4", "s5", "n2", "n3"),
        )
        for ((size, ids) in expected) assertEquals("window $size", ids, load(items, query = mapOf("window_size_type" to size)).ids)
    }

    @Test
    fun aDroppedFullWidthCardGivesWayToAWholeRow() {
        on()
        supply = { videos("n1", "n2") }
        assertEquals(listOf("s1", "s2", "n1", "n2"), load(videos("s1", "s2") + Wide("w", title = "drop")).ids)
    }

    @Test
    fun everyFeedRuleThatDropsACardIsMadeUpFor() {
        class Clip(id: String, @field:SerializedName("cover_right_text") val clock: String) : Card(id)
        val rules = listOf(
            Triple(Features.FEED_AD, emptyMap(), FeedCard("small_cover_v2", "ad_av", "av", AdInfo(true, false))),
            Triple(Features.FEED_FILTER, mapOf("feed_filter_types" to "picture"), FeedCard("small_cover_v2", "picture", "picture", null)),
            Triple(Features.FEED_VIDEO, mapOf("feed_video_duration" to "60"), Clip("short", "00:05")),
        )
        supply = { videos("n1") }
        for ((key, settings, dropped) in rules) {
            rig.config.reload(flags(booleans = mapOf(Features.FEED_REFILL to true, key to true), strings = settings))
            assertEquals(key, listOf("a1", "n1"), load(videos("a1") + dropped).ids)
        }
    }

    @Test
    fun asksForNoMoreThanAPageWhenVideosNeedTheirDetails() {
        rig.config.reload(
            flags(
                booleans = mapOf(Features.FEED_REFILL to true, Features.FEED_KEYWORD to true, Features.FEED_VIDEO to true),
                ints = mapOf("feed_video_level" to 4), strings = mapOf("feed_filter_keywords" to "drop"),
            ),
        )
        supply = { asking -> List(asking.count) { Card("n$it") } }
        assertEquals(10, load(junk(10)).ids.size)
        assertEquals(listOf(10), asked.map { it.count })
    }

    @Test
    fun aDetailSettingOfASwitchedOffRuleDoesNotCount() {
        rig.config.reload(
            flags(
                booleans = mapOf(Features.FEED_REFILL to true, Features.FEED_KEYWORD to true),
                ints = mapOf("feed_video_level" to 4), strings = mapOf("feed_filter_keywords" to "drop"),
            ),
        )
        supply = { asking -> List(asking.count) { Card("n$it") } }
        load(junk(10))
        assertEquals(listOf(20), asked.map { it.count })
    }

    @Test
    fun theWideLayoutThatFillsItselfIsLeftAlone() {
        on()
        enableWideScreenAdaptV2 = true
        supply = { asking -> List(asking.count) { Single("n$it") } }
        val wide = load(listOf(Wide("w")) + page(), query = mapOf("window_size_type" to "3"))
        assertSame(wide.parsed, wide.items)
        assertEquals(0, asked.size)
        assertEquals(listOf("a", "n0"), load(listOf(Single("a"), Single("x", title = "drop"))).ids)
    }

    @Test
    fun aPageCancelledWhileItWaitsIsLeftAsItWas() {
        on()
        val release = CountDownLatch(1)
        supply = {
            loading.cancel()
            release.await(10, TimeUnit.SECONDS)
            videos("n1", "n2", "n3")
        }
        val loaded = load(page())
        assertTrue(asked.single().call.isCanceled())
        release.countDown()
        assertSame(loaded.parsed, loaded.items)
    }

    @Test
    fun aRequestThatIsSlowToBuildUsesUpTheBudget() {
        on()
        refillBudgetMs = 50
        val build = ServiceGenerator.server
        ServiceGenerator.server = { method, args -> build(method, args).also { Thread.sleep(150) } }
        supply = { videos("n1", "n2", "n3") }
        val loaded = load(page())
        assertSame(loaded.parsed, loaded.items)
    }

    @Test
    fun anInterruptedWaitCancelsTheRequestAndStaysInterrupted() {
        on()
        val release = CountDownLatch(1)
        supply = {
            release.await(10, TimeUnit.SECONDS)
            videos("n1", "n2", "n3")
        }
        Thread.currentThread().interrupt()
        val loaded = load(page())
        assertTrue(Thread.interrupted())
        release.countDown()
        assertEquals(listOf(*seven), loaded.ids)
        assertTrue(asked.single().call.isCanceled())
    }

    @Test
    fun notesWhatWasAskedAndWhatCameOfIt() {
        fun recorded(): Map<EventCode, Long> {
            val log = BranchLog({ 0 })
            Trail.recorder = log
            load(page())
            return log.branches().filter { it.feature == Features.FEED_REFILL }.associate { it.code to it.count }
        }
        on()
        supply = { videos("n1", "n2", "n3") }
        assertEquals(mapOf(EventCode.FEED_REFILL_ASKED to 1L, EventCode.FEED_REFILLED to 3L), recorded())
        supplementFlag = 0
        assertEquals(mapOf(EventCode.FEED_REFILL_ASKED to 1L, EventCode.FEED_REFILL_FAILED to 1L), recorded())
    }

    @Test
    fun aRefilledPageIsNumberedThrough() {
        on()
        supply = { videos("n1", "n2", "n3").onEach { it.getExtra().indexInResponse = 1 } }
        assertEquals((1..10).toList(), load(page()).items.map { (it as Card).getExtra().indexInResponse })
    }

    @Test
    fun theFirstPageWaitsLess() {
        on()
        refillBudgetMs = 60_000
        val release = CountDownLatch(1)
        supply = {
            release.await(20, TimeUnit.SECONDS)
            videos("n1", "n2", "n3")
        }
        val started = System.nanoTime()
        assertEquals(listOf(*seven), load(page(), query = mapOf("idx" to "0")).ids)
        release.countDown()
        assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started) < 10)
    }

    @Test
    fun aSingleColumnIsRefilledWithFullWidthCardsButNoBanner() {
        on()
        val banner = BannerCard("banner_single_v8", listOf(BannerItem("static", 1)), null)
        supply = { listOf(banner, Single("n1"), Single("n2")) }
        assertEquals(listOf("w1", "w2", "n1"), load(listOf(Single("w1"), Single("w2"), Single("x", title = "drop"))).ids)
    }
}
