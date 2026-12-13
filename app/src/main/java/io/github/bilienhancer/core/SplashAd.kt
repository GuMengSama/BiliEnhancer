package io.github.bilienhancer.core

import org.json.JSONArray

private const val KNTR = "kntr.srcs.app.splash.model"
private const val LEGACY = "tv.danmaku.bili.splash.ad.model"
private const val LEGACY_CORE = "tv.danmaku.bili.splash.ad.core"

/** A new list per call and mutable: the legacy splash code removes expired items from what it gets. */
private fun noItems() = Outcome.Return(ArrayList<Any?>())

internal val splashAd = Feature(
    key = Features.SPLASH_AD,
    tally = Tally.BLOCKS,
    title = "屏蔽开屏广告",
    summary = "移除冷启动开屏广告并清理磁盘缓存。",
    category = Category.STARTUP,
    defaultOn = false,
    needsRestart = true,
    rules = listOf(
        Rule.Kx("$KNTR.SplashListResponse") {
            it.put("list", JSONArray()).put("show", JSONArray()).put("keep_ids", JSONArray())
        },
        // A show list with an ad in it is one splash ad the user would have seen.
        Rule.Kx("$KNTR.SplashShowResponse") {
            if ((it.optJSONArray("show")?.length() ?: 0) > 0) Blocked.add(1)
            it.put("show", JSONArray())
        },
        Rule.Method(MethodRef("$LEGACY.SplashListResponse", "getSplashList")) { noItems() },
        Rule.Method(MethodRef("$LEGACY.SplashListResponse", "getStrategyList")) { noItems() },
        Rule.Method(MethodRef("$LEGACY.SplashShowResponse", "getStrategyList")) { noItems() },
        // The only place a legacy order is picked, for the background preload and for the cold start itself. With the
        // lists above empty nothing gets preloaded, and the cold start then calls it on the main thread, where it reads
        // and parses the disk cache before the first frame. Skipping it selects nothing and reads nothing. The getters
        // above still block the ads without it.
        Rule.Method(
            MethodRef("$LEGACY_CORE.SplashOrderSelectComponentKt", "loadSplashForShowInner", listOf("boolean", "$LEGACY.SplashSource")),
            optional = true,
        ) { call ->
            // Its first argument is isPreload: a call without it is a splash about to show.
            if (call.args[0] == false) Blocked.add(1)
            Outcome.Return(null)
        },
    ),
)
