package io.github.bilienhancer.core

object SettingsPoints {
    const val PHONE_FRAGMENT = "com.bilibili.app.preferences.BiliPreferencesActivity\$BiliPreferencesFragment"
    const val WIDE_FRAGMENT = "com.bilibili.app.preferences.fragment.WideBiliPreferencesFragment"

    val FRAGMENTS = listOf(PHONE_FRAGMENT, WIDE_FRAGMENT)

    fun create(fragment: String) = MethodRef(fragment, "onCreatePreferences", listOf("android.os.Bundle", "java.lang.String"))

    fun click(fragment: String) = MethodRef(fragment, "onPreferenceTreeClick", listOf("androidx.preference.Preference"))
}
