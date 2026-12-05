package io.github.bilienhancer.core

import org.json.JSONArray

private const val KNTR = "kntr.srcs.app.splash.model"
private const val LEGACY = "tv.danmaku.bili.splash.ad.model"
private const val LEGACY_CORE = "tv.danmaku.bili.splash.ad.core"

/** A new list per call and mutable: the legacy splash code removes expired items from what it gets. */
private fun noItems() = Outcome.Return(ArrayList<Any?>())

internal val splashAd = Feature(
    key = Features.SPLASH_AD,
    title = "屏蔽开屏广告",
    summary = "清空开屏广告的订单、展示策略和缓存保留列表，冷启动不再出现开屏广告，磁盘缓存里的旧广告一并清掉。",
    category = Category.AD,
    defaultOn = false,
    rules = listOf(
        Rule.Kx("$KNTR.SplashListResponse") {
            it.put("list", JSONArray()).put("show", JSONArray()).put("keep_ids", JSONArray())
        },
        Rule.Kx("$KNTR.SplashShowResponse") { it.put("show", JSONArray()) },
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
        ) {
            Outcome.Return(null)
        },
    ),
)
