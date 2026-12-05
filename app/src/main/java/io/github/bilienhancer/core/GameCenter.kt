package io.github.bilienhancer.core

import org.json.JSONArray
import org.json.JSONObject

private const val HOME_TAB_DATA = "tv.danmaku.bili.khomeapi.frame.HomeTabData"
private const val MAIN_RESOURCE_MANAGER = "tv.danmaku.bili.ui.main2.resource.MainResourceManager"

private const val GAME_CENTER_URI = "bilibili://game_center/"
private const val GAME_CENTER_EXACT = "bilibili://game_center"
private const val GAME_CENTER_ACTION = "action://game_center/"

private fun isGameCenter(uri: String?): Boolean {
    if (uri.isNullOrEmpty()) return false
    return uri.startsWith(GAME_CENTER_URI) || uri == GAME_CENTER_EXACT || uri.startsWith(GAME_CENTER_ACTION)
}

private fun dropGameCenterJson(data: JSONObject) {
    val top = data.optJSONArray("top") ?: return
    val kept = JSONArray()
    var changed = false
    for (i in 0 until top.length()) {
        val item = top.opt(i)
        if (item is JSONObject && isGameCenter(item.optString("uri"))) {
            changed = true
        } else {
            kept.put(item)
        }
    }
    if (changed) data.put("top", kept)
}

private fun uriOf(tab: Any): String? = tab.javaClass.getMethod("getUri").invoke(tab) as? String

private fun dropGameCenterTabs(call: Call): Outcome {
    val items = call.args[1] as? List<*> ?: return Outcome.Proceed
    if (items.isEmpty()) return Outcome.Proceed
    val kept = ArrayList<Any?>(items.size)
    var changed = false
    for (item in items) {
        if (item != null && isGameCenter(uriOf(item))) {
            changed = true
        } else {
            kept.add(item)
        }
    }
    return if (changed) Outcome.Rewrite(listOf(call.args[0], kept)) else Outcome.Proceed
}

internal val hideGameCenter = Feature(
    key = Features.HIDE_GAME_CENTER,
    title = "隐藏首页游戏中心",
    summary = "移除首页右上角的游戏中心入口，消息和离线缓存等其他按钮照常显示。修改后从下一次冷启动开始生效。",
    category = Category.BLOAT,
    defaultOn = false,
    rules = listOf(
        Rule.Kx(HOME_TAB_DATA, edit = ::dropGameCenterJson),
        Rule.Method(MethodRef(MAIN_RESOURCE_MANAGER, "d", listOf("int", "java.util.List")), decide = ::dropGameCenterTabs),
    ),
)
