package io.github.bilienhancer.core

import java.lang.reflect.Method
import java.net.URI
import java.net.URISyntaxException
import org.json.JSONArray
import org.json.JSONObject

private const val MAIN_FEED_DATA = "com.bilibili.story.feed.api.MainFeedData"
private const val SUB_FEED_DATA = "com.bilibili.story.feed.api.SubFeedData"
private const val SPACE_AD_DATA = "com.bilibili.story.feed.api.SpaceAdData"

private val AD_GOTOS = setOf("vertical_ad_av", "vertical_ad_live", "vertical_ad_picture")
private val KEPT_CART_GOTOS = setOf("ogv")

/** The host opens the shopping panel or its own ad for these, whatever their link says. */
private val AD_CART_GOTOS = setOf("cart", "ad", "anchor_ad")
private val WEB_HOSTS = setOf("www.bilibili.com", "m.bilibili.com", "bilibili.com")
private val SHORT_HOSTS = setOf("b23.tv", "bili2233.cn", "bili23.cn", "bili33.cn", "bili22.cn")
private val SHORT_OGV_PATH = Regex("""^/(?:ss|ep)\d+/?$""")

private fun isOgvUrl(raw: String?): Boolean {
    if (raw.isNullOrBlank()) return false
    val base = raw.trim().substringBefore('?').substringBefore('#')
    val uri = try {
        URI(base)
    } catch (_: URISyntaxException) {
        return false
    }
    val scheme = uri.scheme?.lowercase() ?: return false
    val host = uri.host?.lowercase() ?: return false
    val path = uri.path.orEmpty().lowercase()
    return when (scheme) {
        "bilibili" -> when (host) {
            "pgc" -> path == "/season" || path.startsWith("/season/") || path.startsWith("/media/")
            "bangumi" -> path.isEmpty() || path == "/" || path.startsWith("/season/") || path.startsWith("/media/")
            else -> false
        }
        "http", "https" -> when (host) {
            in WEB_HOSTS -> path.startsWith("/bangumi/play/") || path.startsWith("/bangumi/media/") ||
                path.startsWith("/bangumi/i/") || path.startsWith("/mobile/bangumi/i/")
            "bangumi.bilibili.com" -> path.startsWith("/anime/")
            in SHORT_HOSTS -> SHORT_OGV_PATH.matches(path)
            else -> false
        }
        else -> false
    }
}

private fun isKeptCart(goto: String?, uri: String?): Boolean = goto in KEPT_CART_GOTOS || goto !in AD_CART_GOTOS && isOgvUrl(uri)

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
        if (cart != null && !isKeptCart(cart.optString("goto"), cart.optString("uri"))) {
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
        val cartUri = cartIcon?.let { findMethod(it, "getJumpUrl")?.invoke(it) as? String }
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
        if (cartIcon != null && !isKeptCart(cartGoto, cartUri)) {
            Blocked.add(1)
            findNullableSetter(item, "setCartIconInfo")?.invoke(item, null)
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
