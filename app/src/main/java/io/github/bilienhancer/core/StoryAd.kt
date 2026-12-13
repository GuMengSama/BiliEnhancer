package io.github.bilienhancer.core

import java.lang.reflect.Method
import org.json.JSONArray
import org.json.JSONObject

private const val MAIN_FEED_DATA = "com.bilibili.story.feed.api.MainFeedData"
private const val SUB_FEED_DATA = "com.bilibili.story.feed.api.SubFeedData"
private const val SPACE_AD_DATA = "com.bilibili.story.feed.api.SpaceAdData"

private val AD_GOTOS = setOf("vertical_ad_av", "vertical_ad_live", "vertical_ad_picture")
private val KEPT_CART_GOTOS = setOf("ogv")

/**
 * What a story card shows of itself that decides whether it stays: the two goto fields, its bottom-left cart entry,
 * and whether it is the video the person opened. Opening a vertical video, from a link or a feed card, loads page
 * `display_id` 1 with that video at `idx` 1; later pages count `display_id` up and restart `idx` at 1.
 */
internal class StoryFacts(val goto: String?, val cardGoto: String?, val cartGoto: String?, displayId: Int?, idx: Int?) {
    val opened = displayId == 1 && idx == 1
}

/**
 * The content types a person can have removed from the vertical-video feed, each identified by a field the feed
 * itself sends. Organic live cards carry goto and card_goto `vertical_live`. A shopping video is an ordinary
 * `vertical_av` card whose cart entry (`story_cart_icon`) has goto `cart`.
 */
internal enum class StoryKind(val key: String, val label: String) {
    LIVE("live", "直播") {
        override fun matches(facts: StoryFacts) = facts.goto == "vertical_live" || facts.cardGoto == "vertical_live"
    },
    SHOPPING("shopping", "带货") {
        override fun matches(facts: StoryFacts) = facts.cartGoto == "cart"
    },
    ;

    abstract fun matches(facts: StoryFacts): Boolean
}

private val storyFilterTypes = MultiChoiceSetting(
    "story_filter_types",
    "同时移除的内容类型",
    StoryKind.entries.map { ChoiceOption(it.key, it.label) },
)

private fun isAdCard(facts: StoryFacts) = facts.goto in AD_GOTOS || facts.cardGoto in AD_GOTOS

/** Ads always go. A card of a type the person selected goes too, unless it is the video they opened. */
private fun shouldDrop(facts: StoryFacts): Boolean {
    if (isAdCard(facts)) return true
    if (facts.opened) return false
    val selected = storyFilterTypes.value
    return selected.isNotEmpty() && StoryKind.entries.any { it.key in selected && it.matches(facts) }
}

private val LEGACY_REST_PATHS = listOf(
    "/x/v2/feed/index/story",
    "/x/v2/feed/index/dynamic/story",
    "/x/v2/feed/index/story/refresh",
    "/x/v2/feed/index/space/story/cursor",
)

private fun purifyStoryFeedJson(data: JSONObject) {
    val items = data.optJSONArray("items") ?: return
    val kept = JSONArray()
    var changed = false
    for (i in 0 until items.length()) {
        val item = items.opt(i)
        if (item !is JSONObject) {
            kept.put(item)
            continue
        }
        val cart = item.optJSONObject("story_cart_icon")
        val facts = StoryFacts(
            item.optString("goto"),
            item.optString("card_goto"),
            cart?.optString("goto"),
            item.optInt("display_id"),
            item.optInt("idx"),
        )
        if (shouldDrop(facts)) {
            Blocked.add(1)
            changed = true
            continue
        }
        if (item.has("ad_info")) {
            item.remove("ad_info")
            changed = true
        }
        if (cart != null && cart.optString("goto") !in KEPT_CART_GOTOS) {
            Blocked.add(1)
            item.remove("story_cart_icon")
            changed = true
        }
        kept.put(item)
    }
    if (changed) data.put("items", kept)
}

private fun clearSpaceAdJson(data: JSONObject) {
    Blocked.add(data.optJSONArray("items")?.length() ?: 0)
    data.put("items", JSONArray())
}

private fun findMethod(target: Any, name: String): Method? =
    target.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 }

private fun findNullableSetter(target: Any, name: String): Method? =
    target.javaClass.methods.firstOrNull {
        it.name == name && it.parameterCount == 1 && !it.parameterTypes[0].isPrimitive
    }

private fun findListSetter(target: Any, name: String): Method? =
    target.javaClass.methods.firstOrNull {
        it.name == name && it.parameterCount == 1 && List::class.java.isAssignableFrom(it.parameterTypes[0])
    }

private fun resolveStoryData(body: Any): Any? {
    val hasItems = findMethod(body, "getItems") != null && findListSetter(body, "setItems") != null
    if (hasItems) return body
    val fromGetter = findMethod(body, "getData")?.invoke(body)
    if (fromGetter != null) return fromGetter
    return body.javaClass.fields.firstOrNull { it.name == "data" }?.get(body)
}

private fun purifyStoryRest(body: Any): Any {
    val data = resolveStoryData(body) ?: return body
    val items = findMethod(data, "getItems")?.invoke(data) as? List<*> ?: return body
    val kept = ArrayList<Any?>(items.size)
    var dropped = false
    for (item in items) {
        if (item == null) {
            kept.add(null)
            continue
        }
        val cartIcon = findMethod(item, "getCartIconInfo")?.invoke(item)
        val cartGoto = cartIcon?.let { findMethod(it, "getEntryGoto")?.invoke(it) as? String }
        val facts = StoryFacts(
            findMethod(item, "getGoto")?.invoke(item) as? String,
            findMethod(item, "getCardGoto")?.invoke(item) as? String,
            cartGoto,
            (findMethod(item, "getDisplayId")?.invoke(item) as? Number)?.toInt(),
            (findMethod(item, "getIdx")?.invoke(item) as? Number)?.toInt(),
        )
        if (shouldDrop(facts)) {
            Blocked.add(1)
            dropped = true
            continue
        }
        findNullableSetter(item, "setAdInfo")?.invoke(item, null)
        if (cartIcon != null) {
            if (cartGoto !in KEPT_CART_GOTOS) {
                Blocked.add(1)
                findNullableSetter(item, "setCartIconInfo")?.invoke(item, null)
            }
        }
        kept.add(item)
    }
    if (dropped) {
        findListSetter(data, "setItems")?.invoke(data, kept)
    }
    return body
}

internal val storyAd = Feature(
    key = Features.STORY_AD,
    tally = Tally.ITEMS,
    title = "屏蔽竖屏视频广告",
    summary = "移除竖屏视频流的广告卡片与左下角带货、推广入口，可另选直播、带货内容一并移除。",
    category = Category.STORY,
    defaultOn = false,
    setting = storyFilterTypes,
    rules = listOf(
        Rule.Kx(MAIN_FEED_DATA, edit = ::purifyStoryFeedJson),
        Rule.Kx(SUB_FEED_DATA, edit = ::purifyStoryFeedJson),
        Rule.Kx(SPACE_AD_DATA, edit = ::clearSpaceAdJson),
    ) + LEGACY_REST_PATHS.map { path ->
        Rule.Rest(path, optional = true, edit = ::purifyStoryRest)
    },
)
