package io.github.bilienhancer.core

import java.lang.reflect.Modifier

internal object AutoRefresh {
    private const val LIVE_HOME = "com.bilibili.bililive.biz.livehome.indexfeed.ui.live.home"
    const val LIVE_HOME_PAGE = "$LIVE_HOME.LiveHomeFragment"

    /** Refreshes 推荐 after a while in the background or on another page. Manual refreshes and the first load do not come here. */
    val recommend = MethodRef(
        "com.bilibili.pegasus.components.AutoRefreshComponent", "g", listOf("com.bilibili.pegasus.data.request.PegasusFlush"), returns = "void",
    )

    /** Refreshes 推荐 when the back key is pressed on it, and does nothing else. */
    val recommendBack = MethodRef(
        "com.bilibili.pegasus.components.AutoRefreshComponent\$onCreate\$3\$1", "invokeSuspend", listOf("java.lang.Object"), returns = "java.lang.Object",
    )

    /** How many milliseconds the old and the new 热门 page may be away before they refresh. */
    val hotInterval = MethodRef("com.bilibili.pegasus.hot.tab.IndexHotFragment", "Ff", returns = "long")
    val newHotInterval = MethodRef("com.bilibili.pegasus.hot.tab.IndexHotFragmentV2", "ff", returns = "long")

    /** What Bilibili itself reads when no interval is configured: never refresh. */
    const val NO_INTERVAL = -1L

    /** Runs the function it gets when the old 直播 page, or a list of one live area, was away for long. */
    val live = MethodRef("h7c", "a", listOf("kotlin.jvm.functions.Function0"), returns = "void")

    /** Refreshes the ranking on the old 直播 page when it was away for long, and does nothing else. */
    val liveRank = MethodRef("$LIVE_HOME.LiveHomePresenter\$tryRefreshTopRank\$1", "invokeSuspend", listOf("java.lang.Object"), returns = "java.lang.Object")

    /** Starts the timer that refreshes the 直播 page with one video per row, which only some accounts get, and does nothing else. */
    val liveVideos = MethodRef("com.bilibili.bililive.biz.livehome.videofeed.player.LiveVideoFeedServiceImpl", "b", returns = "void")

    /** Handles every event of the new 直播 page, which Bilibili has since 9.24. */
    val newLive = MethodRef("com.bilibili.live.tab.l", "F1", listOf("com.bilibili.live.tab.a"), returns = "void")

    /** How the event that the new 直播 page shows again prints. Its other flag says whether it may refresh by itself. */
    const val LIVE_SHOWN = "VisibleChanged(visible=true, "
}

private fun unit(call: Call): Outcome =
    Outcome.Return(Class.forName("kotlin.Unit", false, call.loader).getField("INSTANCE").get(null))

/** Whether [function], a lambda of Bilibili's, was made by an object of the class [owner]. */
private fun madeBy(function: Any, owner: String): Boolean =
    function.javaClass.declaredFields.any { field ->
        if (Modifier.isStatic(field.modifiers) || field.type.isPrimitive) return@any false
        field.isAccessible = true
        field.get(function)?.javaClass?.name == owner
    }

/** Bilibili's own way to come back without a refresh. The page has to hear that it shows, or it would not load at all. */
private fun showWithoutRefresh(call: Call): Outcome {
    val event = call.args[0] ?: return Outcome.Proceed
    if (!event.toString().startsWith(AutoRefresh.LIVE_SHOWN)) return Outcome.Proceed
    val flag = Boolean::class.javaPrimitiveType
    return Outcome.Rewrite(listOf(event.javaClass.getConstructor(flag, flag).newInstance(true, false)))
}

internal val homeAutoRefresh = Feature(
    key = Features.HOME_AUTO_REFRESH,
    title = "阻止首页自动刷新",
    summary = "切回应用或返回首页时保留推荐、热门与直播列表，手动刷新仍可用",
    category = Category.HOME,
    topic = Topic.HOME_FEED,
    defaultOn = false,
    rules = listOf(
        Rule.Method(AutoRefresh.recommend) { Outcome.Return(null) },
        Rule.Method(AutoRefresh.recommendBack, decide = ::unit),
        Rule.Method(AutoRefresh.hotInterval) { Outcome.Return(AutoRefresh.NO_INTERVAL) },
        Rule.Method(AutoRefresh.newHotInterval) { Outcome.Return(AutoRefresh.NO_INTERVAL) },
        Rule.Method(AutoRefresh.live) { call ->
            if (madeBy(call.args[0]!!, AutoRefresh.LIVE_HOME_PAGE)) Outcome.Return(null) else Outcome.Proceed
        },
        Rule.Method(AutoRefresh.liveRank, decide = ::unit),
        Rule.Method(AutoRefresh.liveVideos, optional = true) { Outcome.Return(null) },
        Rule.Method(AutoRefresh.newLive, optional = true, versions = Versions(since = 9_240_000), decide = ::showWithoutRefresh),
    ),
)
