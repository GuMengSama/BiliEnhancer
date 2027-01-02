package io.github.bilienhancer.core

/** The one place a feature is declared. Settings UI, config reads and diagnostics are generated from [all]. */
object Features {
    const val TRACE = "trace"
    const val SPLASH_AD = "splash_ad"
    const val TEEN_POPUP = "teen_popup"
    const val UPDATE_CHECK = "update_check"
    const val HOME_POPUP = "home_popup"
    const val HIDE_GAME_CENTER = "hide_game_center"
    const val HIDE_BOTTOM_BAR = "hide_bottom_bar"
    const val FLOATING_BOTTOM_BAR = "floating_bottom_bar"
    const val FLOATING_CARDS = "floating_cards"
    const val HOME_AUTO_REFRESH = "home_auto_refresh"
    const val FEED_AD = "feed_ad"
    const val FEED_FILTER = "feed_filter"
    const val FEED_ORIGINAL = "feed_original"
    const val FEED_VIDEO = "feed_video"
    const val FEED_KEYWORD = "feed_keyword"
    const val FEED_REFILL = "feed_refill"
    const val POPULAR_AD = "popular_ad"
    const val SEARCH_AD = "search_ad"
    const val REGION_UNLOCK = "region_unlock"
    const val VIEW_AD = "view_ad"
    const val STORY_AD = "story_ad"
    const val RELATE_AD = "relate_ad"
    const val RELATE_FILTER = "relate_filter"
    const val RELATE_VIDEO = "relate_video"
    const val RELATE_KEYWORD = "relate_keyword"
    const val REPLY_AD = "reply_ad"
    const val REPLY_LEVEL = "reply_level"
    const val REPLY_BLOCK = "reply_block"
    const val REPLY_KEYWORD = "reply_keyword"
    const val COMMENT_GIF = "comment_gif"
    const val DYNAMIC_AD = "dynamic_ad"
    const val PAUSE_AD = "pause_ad"
    const val END_PAGE = "end_page"
    const val FULLSCREEN_RELATE = "fullscreen_relate"
    const val REWARD_AD = "reward_ad"
    const val PLAYER_CARD = "player_card"
    const val YST_PASTER = "yst_paster"
    const val DM_COMMAND = "dm_command"
    const val SPONSOR_SKIP = "sponsor_skip"
    const val VIDEO_TOOLS = "video_tools"
    const val VIDEO_QUALITY = "video_quality"
    const val LONG_PRESS_SPEED = "long_press_speed"
    const val SPEED_LOCK = "speed_lock"
    const val TRIPLE_SPEED = "triple_speed"
    const val FAKE_WIFI = "fake_wifi"
    const val BACKGROUND_PLAY = "background_play"
    const val SMALL_WINDOW = "small_window"
    const val SCREEN_CAST = "screen_cast"
    const val BANGUMI_CACHE = "bangumi_cache"
    const val BLOCK_P2P = "block_p2p"
    const val MINE_PURIFY = "mine_purify"
    const val MINE_PURIFY_HIDDEN = "mine_purify_hidden"
    const val FULL_NUMBER = "full_number"
    const val SECURITY_DEFEND = "security_defend"
    const val PERMISSION_PRIVACY = "permission_privacy"
    const val SHARE_CONTACT_PRIVACY = "share_contact_privacy"
    const val NEURON_LOG_PRIVACY = "neuron_log_privacy"
    const val STORY_PRIVACY = "story_privacy"
    const val SHARE_PRIVACY = "share_privacy"
    const val STATISTICS_PRIVACY = "statistics_privacy"
    const val FOREGROUND_PRIVACY = "foreground_privacy"
    const val LIVE_FOLLOW_CARD = "live_follow_card"
    const val LIVE_DOUBLE_TAP = "live_double_tap"
    const val DEVICE_FINGERPRINT = "device_fingerprint"
    const val CRASH_NAVIGATION_PRIVACY = "crash_navigation_privacy"
    const val PUSH_PRIVACY = "push_privacy"
    const val CRASH_PRIVACY = "crash_privacy"
    const val CLIPBOARD_REPORT = "clipboard_report"
    const val AD_APP_LIST = "ad_app_list"
    const val AD_LOCATION = "ad_location"
    const val AD_MMA = "ad_mma"
    const val AD_DEVICE_ID = "ad_device_id"
    const val SEARCH_INPUT_REPORT = "search_input_report"

    val all: List<Feature> = listOf(
        Feature(
            key = TRACE,
            title = "记录网络路由",
            summary = "首次匹配时写入 logcat",
            category = Category.DEBUG,
            defaultOn = false,
        ),
        splashAd,
        teenPopup,
        updateCheck,
        homePopup,
        hideGameCenter,
        hideBottomBar,
        floatingBottomBar,
        floatingCards,
        homeAutoRefresh,
        feedAd,
        feedFilter,
        feedOriginal,
        feedKeyword,
        feedVideo,
        feedRefill,
        popularAd,
        searchAd,
        // First of the player features: it fills the streams the ones after it edit in the same reply.
        regionUnlock,
        viewAd,
        storyAd,
        relateAd,
        relateFilter,
        relateKeyword,
        relateVideo,
        replyAd,
        replyLevel,
        replyBlock,
        replyKeyword,
        commentGif,
        dynamicAd,
        pauseAd,
        endPage,
        fullscreenRelate,
        rewardAd,
        playerCard,
        ystPaster,
        dmCommand,
        sponsorSkip,
        videoQuality,
        // Before tripleSpeed, whose own long press speed is only the fallback.
        longPressSpeed,
        speedLock,
        tripleSpeed,
        fakeWifi,
        videoTools,
        backgroundPlay,
        smallWindow,
        screenCast,
        bangumiCache,
        blockP2p,
        liveFollowCard,
        liveDoubleTap,
        minePurify,
        fullNumber,
        securityDefend,
        clipboardReport,
        searchInputReport,
        adMma,
        adDeviceIds,
        adLocation,
        adAppList,
        pushPrivacy,
        permissionPrivacy,
        sharePrivacy,
        shareContactPrivacy,
        neuronLogPrivacy,
        storyPrivacy,
        statisticsPrivacy,
        foregroundPrivacy,
        deviceFingerprint,
        crashPrivacy,
        crashNavigationPrivacy,
    )

    fun byKey(key: String): Feature? = all.firstOrNull { it.key == key }
}

/**
 * What [flags] sets each feature that needs a restart to, by key, for comparing what Bilibili started with to what is
 * stored now. The settings of a feature are a digest, because a report cuts long fields and gets shared.
 */
fun restartStamps(features: List<Feature>, flags: FlagSource): Map<String, String> =
    features.filter { it.needsRestart && !it.alwaysOn }.associate { feature ->
        val settings = feature.allSettings.map { setting ->
            when (setting) {
                is IntSetting -> setting.accept(flags.getInt(setting.key, setting.default))
                is BoolSetting -> flags.getBoolean(setting.key, setting.default)
                else -> flags.getString(setting.key, null).orEmpty()
            }
        }
        feature.key to when {
            !flags.getBoolean(feature.key, feature.defaultOn) -> "off"
            settings.isEmpty() -> "on"
            else -> "on ${Integer.toHexString(settings.hashCode())}"
        }
    }
