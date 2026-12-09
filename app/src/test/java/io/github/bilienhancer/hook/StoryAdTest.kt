package io.github.bilienhancer.hook

import io.github.bilienhancer.core.AdapterKind
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.flags
import io.github.bilienhancer.core.resourceText
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response

class StoryAdTest {
    private val mainFeedType = "com.bilibili.story.feed.api.MainFeedData"
    private val subFeedType = "com.bilibili.story.feed.api.SubFeedData"
    private val spaceAdType = "com.bilibili.story.feed.api.SpaceAdData"

    private val rig = AdapterRig(registry = Features.all).also { it.enable(Features.STORY_AD) }
    private val kx = KxAdapter(rig.xposed, rig.router, rig.log).also { it.scan(testLoader) }
    private val rest = RestAdapter(rig.xposed, rig.router, rig.log).also { it.scan(testLoader) }
    private val json = Json()
    private val decode = Json::class.java.getMethod("decodeFromString", DeserializationStrategy::class.java, String::class.java)
    private val restSuccess = Response::class.java.getMethod("success", Any::class.java, okhttp3.Response::class.java)

    private fun decode(strategy: DeserializationStrategy<Any>, text: String) =
        rig.xposed.call(decode, json, strategy, text) as String

    private fun restCall(path: String, body: Any?) =
        rig.xposed.call(restSuccess, null, body, okhttp3.Response(path)) as Response

    private fun envelope(data: String) = """{"code":0,"message":"0","data":$data}"""

    private fun envelopeOf(type: String, envelopeName: String = "com.bilibili.story.feed.api.MainFeedResponse") =
        FakeStrategy(
            FakeDescriptor(
                envelopeName,
                listOf("code" to FakeDescriptor("kotlin.Int"), "message" to FakeDescriptor("kotlin.String"), "data" to FakeDescriptor("$type?")),
            ),
        )

    private fun itemJson(
        param: String,
        goto: String,
        cardGoto: String = goto,
        cartGoto: String? = null,
        cartTitle: String? = null,
        withAdInfo: Boolean = false,
    ): JSONObject = JSONObject().apply {
        put("param", param)
        put("goto", goto)
        put("card_goto", cardGoto)
        if (withAdInfo) {
            put("ad_info", JSONObject().put("creative_id", 12345L))
        }
        if (cartGoto != null) {
            put("story_cart_icon", JSONObject().apply {
                put("goto", cartGoto)
                if (cartTitle != null) put("title", cartTitle)
            })
        }
    }

    private fun feedPayload(): String = JSONObject().apply {
        put(
            "items",
            JSONArray().apply {
                put(itemJson("101", "vertical_av", withAdInfo = true))
                put(itemJson("102", "vertical_ad_av", withAdInfo = true))
                put(itemJson("103", "vertical_ad_live", withAdInfo = true))
                put(itemJson("104", "vertical_av", cardGoto = "vertical_ad_picture"))
                put(itemJson("105", "vertical_av", cartGoto = "cart", cartTitle = "购物 | 视频同款 立即购买", withAdInfo = true))
                put(itemJson("106", "vertical_av", cartGoto = "anchor_ad", cartTitle = "点击下载"))
                put(itemJson("107", "vertical_av", cartGoto = "game", cartTitle = "预约游戏"))
                put(itemJson("108", "vertical_av", cartGoto = "vip", cartTitle = "开通大会员"))
                put(itemJson("109", "vertical_pgc", cartGoto = "ogv", cartTitle = "第1话", withAdInfo = true))
            },
        )
        put("offset", 42)
    }.toString()

    private fun assertPurifiedFeed(data: JSONObject) {
        val items = data.getJSONArray("items")
        assertEquals(6, items.length())
        assertEquals(
            listOf("101", "105", "106", "107", "108", "109"),
            (0 until items.length()).map { items.getJSONObject(it).getString("param") },
        )
        for (i in 0 until items.length()) {
            assertFalse("ad_info left on item $i", items.getJSONObject(i).has("ad_info"))
        }
        for (i in 0..4) {
            assertFalse("unwanted story_cart_icon left on item $i", items.getJSONObject(i).has("story_cart_icon"))
        }
        val ogvCart = items.getJSONObject(5).optJSONObject("story_cart_icon")
        assertNotNull(ogvCart)
        assertEquals("ogv", ogvCart!!.getString("goto"))
        assertEquals("第1话", ogvCart.getString("title"))
        assertEquals(42, data.getInt("offset"))
    }

    @Test
    fun mainFeedDataInEnvelopeAndBareDropsAdItemsAndPromoCartsWhileKeepingOgv() {
        val payload = feedPayload()
        val wrapped = JSONObject(decode(envelopeOf(mainFeedType), envelope(payload)))
        assertEquals(0, wrapped.getInt("code"))
        assertPurifiedFeed(wrapped.getJSONObject("data"))

        val bare = JSONObject(decode(FakeStrategy(FakeDescriptor(mainFeedType)), payload))
        assertPurifiedFeed(bare)
    }

    @Test
    fun subFeedDataInEnvelopeDropsAdsAndPromoCartsWhileKeepingOgv() {
        val payload = feedPayload()
        val wrapped = JSONObject(
            decode(envelopeOf(subFeedType, "com.bilibili.story.feed.api.SubFeedResponse"), envelope(payload)),
        )
        assertEquals(0, wrapped.getInt("code"))
        assertPurifiedFeed(wrapped.getJSONObject("data"))
    }

    @Test
    fun spaceAdDataEmptiesItems() {
        val payload = """{"items":[{"param":"ad1","goto":"vertical_ad_av"}],"has_more":false}"""
        val bare = JSONObject(decode(FakeStrategy(FakeDescriptor(spaceAdType)), payload))
        assertEquals(0, bare.getJSONArray("items").length())
        assertFalse(bare.getBoolean("has_more"))

        val wrapped = JSONObject(
            decode(envelopeOf(spaceAdType, "com.bilibili.story.feed.api.SpaceAdResponse"), envelope(payload)),
        )
        assertEquals(0, wrapped.getJSONObject("data").getJSONArray("items").length())
    }

    @Test
    fun disabledFeatureLeavesJsonUntouched() {
        rig.disable(Features.STORY_AD)
        val payload = feedPayload()
        assertSame(payload, decode(FakeStrategy(FakeDescriptor(mainFeedType)), payload))
        val wrappedPayload = envelope(payload)
        assertSame(wrappedPayload, decode(envelopeOf(subFeedType), wrappedPayload))
    }

    /** The host names this getter after the field, `entryGoto`, though the wire name is `goto`. */
    class FakeCartIcon(private val gotoValue: String) {
        fun getEntryGoto(): String = gotoValue
    }

    class FakeStoryItem(
        val id: String,
        private val gotoValue: String,
        private val cardGotoValue: String = gotoValue,
        private var adInfo: Any? = null,
        private var cartIconInfo: FakeCartIcon? = null,
        private val displayId: Int = 0,
        private val idx: Int = 0,
    ) {
        fun getDisplayId(): Int = displayId
        fun getIdx(): Int = idx
        fun getGoto(): String = gotoValue
        fun getCardGoto(): String = cardGotoValue
        fun getAdInfo(): Any? = adInfo
        fun setAdInfo(info: Any?) {
            adInfo = info
        }
        fun getCartIconInfo(): FakeCartIcon? = cartIconInfo
        fun setCartIconInfo(info: FakeCartIcon?) {
            cartIconInfo = info
        }
    }

    class FakeStoryData(private var items: MutableList<FakeStoryItem>) {
        fun getItems(): List<FakeStoryItem> = items
        fun setItems(next: List<FakeStoryItem>) {
            items = next.toMutableList()
        }
    }

    class FakeStoryResponse(@JvmField var data: FakeStoryData?) {
        fun getData(): FakeStoryData? = data
    }

    class FakeStoryFieldOnlyResponse(@JvmField var data: FakeStoryData?)

    private fun fakeItems(): MutableList<FakeStoryItem> = mutableListOf(
        FakeStoryItem("organic", "vertical_av", adInfo = "ad_meta"),
        FakeStoryItem("ad_av", "vertical_ad_av", adInfo = "ad_meta"),
        FakeStoryItem("ad_live", "vertical_ad_live"),
        FakeStoryItem("ad_pic", "vertical_av", cardGotoValue = "vertical_ad_picture"),
        FakeStoryItem("shop", "vertical_av", adInfo = "ad_meta", cartIconInfo = FakeCartIcon("cart")),
        FakeStoryItem("ogv", "vertical_pgc", adInfo = "ad_meta", cartIconInfo = FakeCartIcon("ogv")),
    )

    private fun assertFakeItemsPurified(items: List<FakeStoryItem>) {
        assertEquals(listOf("organic", "shop", "ogv"), items.map { it.id })
        assertNull(items[0].getAdInfo())
        assertNull(items[1].getAdInfo())
        assertNull(items[1].getCartIconInfo())
        assertNull(items[2].getAdInfo())
        assertEquals("ogv", items[2].getCartIconInfo()?.getEntryGoto())
    }

    @Test
    fun legacyRestPathsDropAdsAndShoppingCartWhilePreservingOgvCart() {
        val response = FakeStoryResponse(FakeStoryData(fakeItems()))
        val outResponse = restCall("/x/v2/feed/index/story", response).body as FakeStoryResponse
        assertSame(response, outResponse)
        assertFakeItemsPurified(outResponse.getData()!!.getItems())

        val directData = FakeStoryData(fakeItems())
        val outData = restCall("/x/v2/feed/index/story/refresh", directData).body as FakeStoryData
        assertSame(directData, outData)
        assertFakeItemsPurified(outData.getItems())

        val fieldOnly = FakeStoryFieldOnlyResponse(FakeStoryData(fakeItems()))
        restCall("/x/v2/feed/index/dynamic/story", fieldOnly)
        assertFakeItemsPurified(fieldOnly.data!!.getItems())
    }

    @Test
    fun statusIsActiveWhenKxIsInstalledEvenIfRestIsMissing() {
        val bareRig = AdapterRig(registry = Features.all).also { it.enable(Features.STORY_AD) }
        val bareKx = KxAdapter(bareRig.xposed, bareRig.router, bareRig.log).also { it.scan(testLoader) }
        val missingRest = RestAdapter(bareRig.xposed, bareRig.router, bareRig.log).also {
            it.scan(HidingLoader(setOf("retrofit2.Response")))
        }
        assertEquals(PointStatus.Installed(Locator.NAME), bareKx.status)
        assertTrue(missingRest.status is PointStatus.NotFound)

        val statusBefore = bareRig.router.featureStatuses(
            mapOf(bareKx.id to bareKx.status, missingRest.id to missingRest.status),
        ).first { it.key == Features.STORY_AD }.status
        assertEquals(HookStatus.Active(0), statusBefore)

        bareRig.xposed.call(decode, json, envelopeOf(mainFeedType), envelope(feedPayload()))
        val statusAfter = bareRig.router.featureStatuses(
            mapOf(bareKx.id to bareKx.status, missingRest.id to missingRest.status),
        ).first { it.key == Features.STORY_AD }.status
        assertEquals(HookStatus.Active(1), statusAfter)
        assertTrue(bareRig.router.isActive(AdapterKind.KX))
    }

    @Test
    fun statusCountsBothKxAndRestHitsWhenBothAreInstalled() {
        decode(envelopeOf(mainFeedType), envelope(feedPayload()))
        restCall("/x/v2/feed/index/story", FakeStoryResponse(FakeStoryData(fakeItems())))
        val status = rig.router.featureStatuses(
            mapOf(kx.id to kx.status, rest.id to rest.status),
        ).first { it.key == Features.STORY_AD }.status
        assertEquals(HookStatus.Active(2), status)
    }

    // Pages of the vertical-video feed as Bilibili 9.21.0 sent them, cut down to the fields a rule reads, see
    // story/README.md. Each test says what a person who picked a set of types sees: the cards that survive.

    private val adPage = "story/ad-page.json"
    private val livePage = "story/live-page.json"
    private val shoppingPage = "story/shopping-page.json"

    @Before
    fun noTypesPicked() = pick()

    /** The story feed switch on, with exactly [types] picked in 同时移除的内容类型. */
    private fun pick(vararg types: String, on: Boolean = true) {
        rig.config.reload(
            flags(
                booleans = mapOf(Features.STORY_AD to on),
                strings = mapOf("story_filter_types" to types.joinToString(",")),
            ),
        )
    }

    private fun itemsOf(text: String): JSONArray = JSONObject(text).getJSONObject("data").getJSONArray("items")

    private fun params(items: JSONArray): List<String> = (0 until items.length()).map { items.getJSONObject(it).getString("param") }

    /** Params of the cards the kotlinx-serialization story feed shows from the page [text]. */
    private fun shownByKx(text: String): List<String> = params(itemsOf(decode(envelopeOf(mainFeedType), text)))

    /** Params of the cards the retrofit story feed shows from the page [text], built from the same items. */
    private fun shownByRest(text: String): List<String> {
        val items = itemsOf(text)
        val cards = (0 until items.length()).map { i ->
            val item = items.getJSONObject(i)
            FakeStoryItem(
                id = item.getString("param"),
                gotoValue = item.getString("goto"),
                cardGotoValue = item.getString("card_goto"),
                adInfo = item.opt("ad_info"),
                cartIconInfo = item.optJSONObject("story_cart_icon")?.let { FakeCartIcon(it.getString("goto")) },
                displayId = item.optInt("display_id"),
                idx = item.optInt("idx"),
            )
        }
        val response = FakeStoryResponse(FakeStoryData(cards.toMutableList()))
        val out = restCall("/x/v2/feed/index/story", response).body as FakeStoryResponse
        return out.getData()!!.getItems().map { it.id }
    }

    private fun assertShownText(expected: List<String>, text: String, what: String) {
        assertEquals("kotlinx feed of $what", expected, shownByKx(text))
        assertEquals("retrofit feed of $what", expected, shownByRest(text))
    }

    private fun assertShown(expected: List<String>, page: String) = assertShownText(expected, resourceText(page), page)

    private fun assertShown(expected: List<String>, page: JSONObject) = assertShownText(expected, page.toString(), "a built page")

    /**
     * A story page as the host sends it when a person opens a vertical video, from a bilibili://story/<aid> link or
     * a tap on a home-feed card: page `display_id` 1 starts with the opened video at `idx` 1 (seen on 9.21.0,
     * 2026-12-09). Later pages count `display_id` up and restart `idx` at 1.
     */
    private fun storyPage(displayId: Int, vararg cards: JSONObject) = JSONObject().put(
        "data",
        JSONObject().put(
            "items",
            JSONArray().apply {
                cards.forEachIndexed { i, card -> put(card.put("display_id", displayId).put("idx", i + 1)) }
            },
        ),
    )

    @Test
    fun theVideoThePersonOpenedStaysEvenWhenItsTypeIsPicked() {
        pick("shopping", "live")
        val opened = storyPage(
            1,
            itemJson("opened_shop", "vertical_av", cartGoto = "cart"),
            itemJson("next_shop", "vertical_av", cartGoto = "cart"),
            itemJson("organic", "vertical_av"),
            itemJson("live", "vertical_live"),
        )
        assertShown(listOf("opened_shop", "organic"), opened)
        val openedLive = storyPage(1, itemJson("opened_live", "vertical_live"), itemJson("organic", "vertical_av"))
        assertShown(listOf("opened_live", "organic"), openedLive)
    }

    @Test
    fun theFirstCardOfALaterPageIsNotTreatedAsOpened() {
        pick("shopping")
        val later = storyPage(2, itemJson("shop", "vertical_av", cartGoto = "cart"), itemJson("organic", "vertical_av"))
        assertShown(listOf("organic"), later)
    }

    @Test
    fun anOpenedAdStillLeaves() {
        val opened = storyPage(1, itemJson("ad", "vertical_ad_av"), itemJson("organic", "vertical_av"))
        assertShown(listOf("organic"), opened)
    }

    @Test
    fun withNoTypePickedOnlyAdsLeaveAndLiveAndShoppingVideosStay() {
        assertShown(listOf("117755521013781", "23558742", "117750555088326", "117620112103229"), livePage)
        assertShown(listOf("117709165560746", "117728023157402", "117563807766583"), shoppingPage)
        assertShown(listOf("117753021205166", "117732553003306", "117632544017630", "117732402010584"), adPage)
    }

    @Test
    fun pickingLiveRemovesTheLiveRoomCardAndNothingElse() {
        pick("live")
        assertShown(listOf("117755521013781", "117750555088326", "117620112103229"), livePage)
        assertShown(listOf("117709165560746", "117728023157402", "117563807766583"), shoppingPage)
        assertShown(listOf("117753021205166", "117732553003306", "117632544017630", "117732402010584"), adPage)
    }

    @Test
    fun pickingShoppingRemovesVideosWithAShoppingCartButKeepsMusicAndSpotlightCartVideos() {
        pick("shopping")
        assertShown(listOf("117728023157402"), shoppingPage)
        assertShown(listOf("117753021205166", "117732553003306", "117632544017630", "117732402010584"), adPage)
        assertShown(listOf("117755521013781", "23558742", "117750555088326", "117620112103229"), livePage)
    }

    @Test
    fun pickingBothRemovesBothAndTheOrderOfTheRestIsKept() {
        pick("shopping", "live")
        assertShown(listOf("117755521013781", "117750555088326", "117620112103229"), livePage)
        assertShown(listOf("117728023157402"), shoppingPage)
    }

    @Test
    fun anUnknownTypeInTheStoredSelectionPicksNothing() {
        pick("short_drama", "ogv")
        assertShown(listOf("117755521013781", "23558742", "117750555088326", "117620112103229"), livePage)
    }

    @Test
    fun withTheSwitchOffNothingLeavesWhateverTypesArePicked() {
        pick("live", "shopping", on = false)
        val live = resourceText(livePage)
        assertSame(live, decode(envelopeOf(mainFeedType), live))
        assertEquals(params(itemsOf(live)), shownByRest(live))
    }

    @Test
    fun theRemainingCardsLoseTheirAdInfoAndPromoCartsWhateverIsPicked() {
        pick("live")
        val out = JSONObject(decode(envelopeOf(mainFeedType), resourceText(adPage))).getJSONObject("data").getJSONArray("items")
        for (i in 0 until out.length()) {
            val item = out.getJSONObject(i)
            assertFalse("${item.getString("param")} keeps ad_info", item.has("ad_info"))
            assertFalse("${item.getString("param")} keeps its cart", item.has("story_cart_icon"))
        }
    }
}
