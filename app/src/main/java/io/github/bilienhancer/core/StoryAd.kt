package io.github.bilienhancer.core

import java.lang.reflect.Method
import org.json.JSONArray
import org.json.JSONObject

private const val MAIN_FEED_DATA = "com.bilibili.story.feed.api.MainFeedData"
private const val SUB_FEED_DATA = "com.bilibili.story.feed.api.SubFeedData"
private const val SPACE_AD_DATA = "com.bilibili.story.feed.api.SpaceAdData"

private val AD_GOTOS = setOf("vertical_ad_av", "vertical_ad_live", "vertical_ad_picture")
private val KEPT_CART_GOTOS = setOf("ogv")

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
        if (item.optString("goto") in AD_GOTOS || item.optString("card_goto") in AD_GOTOS) {
            changed = true
            continue
        }
        if (item.has("ad_info")) {
            item.remove("ad_info")
            changed = true
        }
        val cart = item.optJSONObject("story_cart_icon")
        if (cart != null && cart.optString("goto") !in KEPT_CART_GOTOS) {
            item.remove("story_cart_icon")
            changed = true
        }
        kept.put(item)
    }
    if (changed) data.put("items", kept)
}

private fun clearSpaceAdJson(data: JSONObject) {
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
        val goto = findMethod(item, "getGoto")?.invoke(item) as? String
        val cardGoto = findMethod(item, "getCardGoto")?.invoke(item) as? String
        if (goto in AD_GOTOS || cardGoto in AD_GOTOS) {
            dropped = true
            continue
        }
        findNullableSetter(item, "setAdInfo")?.invoke(item, null)
        val cartIcon = findMethod(item, "getCartIconInfo")?.invoke(item)
        if (cartIcon != null) {
            val cartGoto = findMethod(cartIcon, "getEntryGoto")?.invoke(cartIcon) as? String
            if (cartGoto !in KEPT_CART_GOTOS) {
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
    title = "屏蔽竖屏视频广告",
    summary = "移除竖屏视频流的广告卡片与左下角带货、推广入口。",
    category = Category.PLAYER,
    defaultOn = false,
    rules = listOf(
        Rule.Kx(MAIN_FEED_DATA, edit = ::purifyStoryFeedJson),
        Rule.Kx(SUB_FEED_DATA, edit = ::purifyStoryFeedJson),
        Rule.Kx(SPACE_AD_DATA, edit = ::clearSpaceAdJson),
    ) + LEGACY_REST_PATHS.map { path ->
        Rule.Rest(path, optional = true, edit = ::purifyStoryRest)
    },
)
