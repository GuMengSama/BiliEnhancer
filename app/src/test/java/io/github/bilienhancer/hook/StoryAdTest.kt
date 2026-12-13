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
    ): JSONObject = JSONObject().apply {
        put("param", param)
        put("goto", goto)
        put("card_goto", cardGoto)
        if (cartGoto != null) {
            put("story_cart_icon", JSONObject().put("goto", cartGoto))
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
}
