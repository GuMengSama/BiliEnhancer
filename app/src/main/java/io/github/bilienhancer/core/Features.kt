package io.github.bilienhancer.core

/** The one place a feature is declared. Settings UI, config reads and diagnostics are generated from [all]. */
object Features {
    const val TRACE = "trace"
    const val SPLASH_AD = "splash_ad"
    const val TEEN_POPUP = "teen_popup"
    const val UPDATE_CHECK = "update_check"
    const val HOME_POPUP = "home_popup"
    const val HIDE_GAME_CENTER = "hide_game_center"
    const val FEED_AD = "feed_ad"
    const val POPULAR_AD = "popular_ad"
    const val SEARCH_AD = "search_ad"
    const val VIEW_AD = "view_ad"
    const val RELATE_AD = "relate_ad"
    const val REPLY_AD = "reply_ad"
    const val REPLY_LEVEL = "reply_level"
    const val REPLY_BLOCK = "reply_block"
    const val DYNAMIC_AD = "dynamic_ad"
    const val PAUSE_AD = "pause_ad"
    const val PLAYER_CARD = "player_card"
    const val SPONSOR_SKIP = "sponsor_skip"
    const val BACKGROUND_PLAY = "background_play"
    const val SMALL_WINDOW = "small_window"

    val all: List<Feature> = listOf(
        Feature(
            key = TRACE,
            title = "记录网络路由",
            summary = "把适配层看到的每条路由（gRPC 调用名、REST 路径、kotlinx 序列化名）首次出现时写入 logcat，标签 BiliEnhancer。",
            category = Category.MISC,
            defaultOn = false,
        ),
        splashAd,
        teenPopup,
        updateCheck,
        homePopup,
        hideGameCenter,
        feedAd,
        popularAd,
        searchAd,
        viewAd,
        relateAd,
        replyAd,
        replyLevel,
        replyBlock,
        dynamicAd,
        pauseAd,
        playerCard,
        sponsorSkip,
        backgroundPlay,
        smallWindow,
    )

    fun byKey(key: String): Feature? = all.firstOrNull { it.key == key }

    fun using(pointId: String): List<Feature> = all.filter { feature -> feature.rules.any { it.point == pointId } }
}
