package io.github.bilienhancer.core

object SettingsPoints {
    const val MINE_FRAGMENT = "tv.danmaku.bili.ui.main2.mine.HomeUserCenterFragment"
    const val ACCOUNT_MINE = "tv.danmaku.bili.ui.main2.api.AccountMine"
    const val MENU_GROUP = "com.bilibili.lib.homepage.mine.MenuGroup"
    const val MENU_ITEM = "com.bilibili.lib.homepage.mine.MenuGroup\$Item"

    val MINE_SECTIONS_UPDATE = MethodRef(MINE_FRAGMENT, "Uf", listOf(ACCOUNT_MINE))

    const val MINE_PREFERENCE_URI = "activity://main/preference"
    const val MINE_ENTRY_URI = "bilibili://bilienhancer/settings"
    const val MINE_ENTRY_ICON_RES = "ic_mine_setting"
    const val MINE_ENTRY_ID = 9000001L

    /** An exported link into Bilibili that opens the in-host settings whatever the style. The module app uses it, as [HOST_ACTIVITY] is not exported. */
    const val HOST_SETTINGS_LINK = "bilibili://root/bilienhancer"

    const val BLROUTER = "com.bilibili.lib.blrouter.BLRouter"
    const val ROUTE_REQUEST = "com.bilibili.lib.blrouter.RouteRequest"
    const val ROUTE_RESPONSE = "com.bilibili.lib.blrouter.RouteResponse"

    val BLROUTER_ROUTE_TO = MethodRef(BLROUTER, "routeTo", listOf(ROUTE_REQUEST, "android.content.Context"))

    const val MAIN_FRAME_FRAGMENT = "tv.danmaku.bili.ui.main2.basic.BaseMainFrameFragment"
    const val AVATAR_LAYOUT_ID = "avatar_layout"

    val MAIN_FRAME_VIEW_CREATED = MethodRef(MAIN_FRAME_FRAGMENT, "onViewCreated", listOf("android.view.View", "android.os.Bundle"))

    /** The host's settings activity. It builds its page from [EXTRA_FRAGMENT] and titles it with [EXTRA_TITLE]. */
    const val HOST_ACTIVITY = "com.bilibili.app.preferences.BiliPreferencesActivity"
    const val EXTRA_FRAGMENT = "extra:key:fragment"
    const val EXTRA_TITLE = "extra:key:title"

    /** A small host page the activity can open by name. BiliEnhancer's page takes its place when [Contract.EXTRA_IN_APP] is set. */
    const val CARRIER_FRAGMENT = "com.bilibili.app.preferences.fragment.WatermarkSettingsPrefFragment"

    val CARRIER_CREATE = create(CARRIER_FRAGMENT)

    /** What the settings entries hook, which no feature's rules name. */
    val all = listOf(MINE_SECTIONS_UPDATE, BLROUTER_ROUTE_TO, CARRIER_CREATE, MAIN_FRAME_VIEW_CREATED)

    /** The extras that open [HOST_ACTIVITY] on BiliEnhancer's page, or a specific [category] sub-page. */
    fun inAppExtras(title: String, category: Category? = null): Map<String, Any> = buildMap {
        put(EXTRA_FRAGMENT, CARRIER_FRAGMENT)
        put(EXTRA_TITLE, title)
        put(Contract.EXTRA_IN_APP, true)
        if (category != null) put(Contract.EXTRA_CATEGORY, category.name)
    }

    fun create(fragment: String) = MethodRef(fragment, "onCreatePreferences", listOf("android.os.Bundle", "java.lang.String"))
}
