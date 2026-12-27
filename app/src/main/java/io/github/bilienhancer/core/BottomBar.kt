package io.github.bilienhancer.core

import org.json.JSONObject

private const val HOME_TAB_DATA = "tv.danmaku.bili.khomeapi.frame.HomeTabData"
private const val MAIN_RESOURCE_MANAGER = "tv.danmaku.bili.ui.main2.resource.MainResourceManager"

/** The option keys are the `tab_id`s the server sends, so a rule looks them up as they are. */
private val hiddenTabs = MultiChoiceSetting(
    "hide_bottom_tabs",
    "要隐藏的入口",
    listOf(
        ChoiceOption("home", "首页"),
        ChoiceOption("dynamic", "关注"),
        ChoiceOption("publish", "发布"),
        ChoiceOption("会员购Bottom", "会员购"),
        ChoiceOption("我的Bottom", "我的"),
    ),
)

/** The chosen entries, none when all are: the server may send an entry that is not an option, and only that one would be left. */
private fun chosenTabs(): Set<String> = hiddenTabs.value.takeIf { it.size < hiddenTabs.options.size }.orEmpty()

/** Whether to drop [dropped] of [total] tabs: never all of them, so the bar is not left empty. */
private fun worthDropping(dropped: Int, total: Int) = dropped in 1 until total

private fun dropBottomJson(data: JSONObject) {
    val hidden = chosenTabs()
    if (hidden.isEmpty()) return
    val bottom = data.optJSONArray("bottom") ?: return
    val isHidden = { i: Int -> bottom.optJSONObject(i)?.optString("tab_id") in hidden }
    if (!worthDropping((0 until bottom.length()).count(isHidden), bottom.length())) return
    for (i in bottom.length() - 1 downTo 0) if (isHidden(i)) bottom.remove(i)
}

private fun dropBottomTabs(call: Call): Outcome {
    val hidden = chosenTabs()
    if (hidden.isEmpty()) return Outcome.Proceed
    val tabs = call.args[1] as? List<*> ?: return Outcome.Proceed
    val tabId = tabs.firstOrNull()?.javaClass?.getMethod("getReporterId") ?: return Outcome.Proceed
    // Bilibili sorts the list it gets and later writes the original to its tab cache, so this is a mutable copy.
    val kept = tabs.filterTo(ArrayList(tabs.size)) { tabId.invoke(it) !in hidden }
    return if (worthDropping(tabs.size - kept.size, tabs.size)) Outcome.Rewrite(listOf(call.args[0], kept)) else Outcome.Proceed
}

internal val hideBottomBar = Feature(
    key = Features.HIDE_BOTTOM_BAR,
    title = "隐藏底栏入口",
    summary = "全选时不生效",
    category = Category.HOME,
    topic = Topic.HOME_ENTRY,
    defaultOn = false,
    needsRestart = true,
    setting = hiddenTabs,
    rules = listOf(
        Rule.Kx(HOME_TAB_DATA, edit = ::dropBottomJson),
        Rule.Method(MethodRef(MAIN_RESOURCE_MANAGER, "e", listOf("int", "java.util.List")), decide = ::dropBottomTabs),
    ),
)

internal val floatingBottomBar = Feature(
    key = Features.FLOATING_BOTTOM_BAR,
    title = "悬浮底栏",
    summary = "底栏变为悬浮毛玻璃胶囊，可左右滑动切换",
    category = Category.HOME,
    topic = Topic.HOME_ENTRY,
    defaultOn = false,
    needsRestart = true,
    rules = listOf(Rule.Method(SettingsPoints.MAIN_FRAME_VIEW_CREATED) { Outcome.Watched }),
)
