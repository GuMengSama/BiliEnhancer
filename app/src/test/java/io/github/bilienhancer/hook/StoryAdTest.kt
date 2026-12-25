package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Features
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class StoryAdTest {
    private val mainFeedType = "com.bilibili.story.feed.api.MainFeedData"
    private val adPage = "story/ad-page.json"
    private val livePage = "story/live-page.json"
    private val shoppingPage = "story/shopping-page.json"

    private val rig = AdapterRig(registry = Features.all)
    private val json = Json()
    private val decode = Json::class.java.getMethod("decodeFromString", DeserializationStrategy::class.java, String::class.java)

    @Before
    fun install() {
        KxAdapter(rig.xposed, rig.router, rig.log).scan(testLoader)
        pick()
    }

    private fun decode(strategy: DeserializationStrategy<Any>, text: String) =
        rig.xposed.call(decode, json, strategy, text) as String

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
        cartUri: String? = null,
    ): JSONObject = JSONObject().apply {
        put("param", param)
        put("goto", goto)
        put("card_goto", cardGoto)
        if (cartGoto != null || cartUri != null) {
            put(
                "story_cart_icon",
                JSONObject().apply {
                    if (cartGoto != null) put("goto", cartGoto)
                    if (cartUri != null) put("uri", cartUri)
                },
            )
        }
    }

    private fun pick(vararg types: String) {
        rig.config.reload(
            flags(
                booleans = mapOf(Features.STORY_AD to true),
                strings = mapOf("story_filter_types" to types.joinToString(",")),
            ),
        )
    }

    private fun itemsOf(text: String): JSONArray = JSONObject(text).getJSONObject("data").getJSONArray("items")

    private fun params(items: JSONArray): List<String> = (0 until items.length()).map { items.getJSONObject(it).getString("param") }

    private fun shownByKx(text: String): List<String> = params(itemsOf(decode(envelopeOf(mainFeedType), text)))

    private fun assertShown(expected: List<String>, page: String) =
        assertEquals(page, expected, shownByKx(resourceText(page)))

    private fun assertShown(expected: List<String>, page: JSONObject) =
        assertEquals("a built page", expected, shownByKx(page.toString()))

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
    fun pickingShoppingRemovesVideosWithAShoppingCartButKeepsMusicAndSpotlightCartVideos() {
        pick("shopping")
        assertShown(listOf("117728023157402"), shoppingPage)
        assertShown(listOf("117753021205166", "117732553003306", "117632544017630", "117732402010584"), adPage)
        assertShown(listOf("117755521013781", "23558742", "117750555088326", "117620112103229"), livePage)
    }

    @Test
    fun onlyRecognizedSelectionsRemoveLiveRooms() {
        pick("short_drama", "ogv")
        assertShown(listOf("117755521013781", "23558742", "117750555088326", "117620112103229"), livePage)
        pick("live")
        assertShown(listOf("117755521013781", "117750555088326", "117620112103229"), livePage)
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

    @Test
    fun cartEntriesLeadingToBangumiOrPgcStayAndOtherEntriesLeave() {
        val page = storyPage(
            1,
            itemJson("ogv_goto", "vertical_av", cartGoto = "ogv"),
            itemJson("charge_ep", "vertical_av", cartGoto = "charge", cartUri = "bilibili://pgc/season/ep/12345?from=story&extra={\"a\":1}"),
            itemJson("charge_web", "vertical_av", cartGoto = "charge", cartUri = "https://www.bilibili.com/bangumi/play/ss45678?from_spmid=1"),
            itemJson("short_ep", "vertical_av", cartGoto = "youku_program", cartUri = "https://b23.tv/ep999"),
            itemJson("shop", "vertical_av", cartGoto = "cart", cartUri = "https://mall.bilibili.com/detail.html?itemsId=1"),
            itemJson("shop_of_a_season", "vertical_av", cartGoto = "cart", cartUri = "bilibili://pgc/season/1"),
            itemJson("ad_of_a_season", "vertical_av", cartGoto = "anchor_ad", cartUri = "bilibili://pgc/season/1"),
            itemJson("music", "vertical_av", cartGoto = "music_new", cartUri = "bilibili://music/detail/1"),
            itemJson("topic", "vertical_av", cartGoto = "topic_new", cartUri = "bilibili://pegasus/channel/v2/1"),
            itemJson("cheese", "vertical_av", cartGoto = "charge", cartUri = "https://www.bilibili.com/cheese/play/ss123"),
            itemJson("feedback", "vertical_av", cartGoto = "charge", cartUri = "bilibili://bangumi/feedback"),
            itemJson("promo_with_query", "vertical_av", cartGoto = "charge", cartUri = "https://www.bilibili.com/blackboard/act.html?next=https://www.bilibili.com/bangumi/play/ss1"),
        )
        val out = itemsOf(decode(envelopeOf(mainFeedType), page.toString()))
        val keptCarts = (0 until out.length())
            .map { out.getJSONObject(it) }
            .filter { it.has("story_cart_icon") }
            .map { it.getString("param") }
        assertEquals(listOf("ogv_goto", "charge_ep", "charge_web", "short_ep"), keptCarts)
    }

    class FakeCartIcon(private val entryGoto: String?, private val jumpUrl: String?) {
        fun getEntryGoto(): String? = entryGoto
        fun getJumpUrl(): String? = jumpUrl
    }

    class FakeStoryItem(private var cart: FakeCartIcon?) {
        private var adInfo: Any? = null
        fun getGoto(): String = "vertical_av"
        fun getCardGoto(): String = "vertical_av"
        fun getDisplayId(): Int = 1
        fun getIdx(): Int = 1
        fun getCartIconInfo(): FakeCartIcon? = cart
        fun setCartIconInfo(value: FakeCartIcon?) { cart = value }
        fun setAdInfo(value: Any?) { adInfo = value }
    }

    class FakeStoryResponse(private var items: List<FakeStoryItem>) {
        fun getItems(): List<FakeStoryItem> = items
        fun setItems(value: List<FakeStoryItem>) { items = value }
    }

    @Test
    fun legacyRestAlsoKeepsBangumiEntriesByJumpUrlAndDropsOtherEntries() {
        val bangumi = FakeStoryItem(FakeCartIcon("charge", "bilibili://bangumi/season/12345"))
        val ogv = FakeStoryItem(FakeCartIcon("ogv", null))
        val music = FakeStoryItem(FakeCartIcon("music_new", "bilibili://music/detail/1"))
        val body = FakeStoryResponse(listOf(bangumi, ogv, music))

        rig.router.applyRest("/x/v2/feed/index/story", body)

        assertNotNull(bangumi.getCartIconInfo())
        assertNotNull(ogv.getCartIconInfo())
        assertNull(music.getCartIconInfo())
        assertTrue(body.getItems().size == 3)
    }
}
