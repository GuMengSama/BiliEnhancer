package io.github.bilienhancer.core

object SettingsPoints {
    const val PHONE_FRAGMENT = "com.bilibili.app.preferences.BiliPreferencesActivity\$BiliPreferencesFragment"
    const val WIDE_FRAGMENT = "com.bilibili.app.preferences.fragment.WideBiliPreferencesFragment"

    val FRAGMENTS = listOf(PHONE_FRAGMENT, WIDE_FRAGMENT)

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

    /** The extras that open [HOST_ACTIVITY] on BiliEnhancer's page, or a specific [category] sub-page. */
    fun inAppExtras(title: String, category: Category? = null): Map<String, Any> = buildMap {
        put(EXTRA_FRAGMENT, CARRIER_FRAGMENT)
        put(EXTRA_TITLE, title)
        put(Contract.EXTRA_IN_APP, true)
        if (category != null) put(Contract.EXTRA_CATEGORY, category.name)
    }

    fun create(fragment: String) = MethodRef(fragment, "onCreatePreferences", listOf("android.os.Bundle", "java.lang.String"))

    fun click(fragment: String) = MethodRef(fragment, "onPreferenceTreeClick", listOf("androidx.preference.Preference"))
}
