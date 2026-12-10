package io.github.bilienhancer.core

/** Which page Bilibili opens for BiliEnhancer's settings. */
enum class SettingsStyle(val label: String, val summary: String) {
    HOST("哔哩哔哩风格", "和哔哩哔哩的设置页一致，不离开哔哩哔哩"),
    APP("App 风格", "在 BiliEnhancer 应用里打开");

    companion object {
        fun of(value: Int): SettingsStyle = entries.getOrElse(value) { HOST }
    }
}

/** How the home page draws the module's status. */
enum class StatusCardStyle(val label: String) {
    GLOW("光晕"),
    BENTO("磁贴");

    companion object {
        fun of(value: Int): StatusCardStyle = entries.getOrElse(value) { GLOW }
    }
}

/**
 * Settings that belong to no feature. Each is an [IntSetting] stored as its enum's position, so a new entry goes at the
 * end of its enum, and both the host and the module app read and write it like any other setting.
 */
object Appearance {
    val SETTINGS_STYLE = IntSetting("settings_style", "设置页风格", SettingsStyle.entries.indices, SettingsStyle.HOST.ordinal) { SettingsStyle.of(it).label }

    val STATUS_CARD = IntSetting("status_card", "主页状态卡", StatusCardStyle.entries.indices, StatusCardStyle.GLOW.ordinal) { StatusCardStyle.of(it).label }

    val all: List<IntSetting> = listOf(SETTINGS_STYLE, STATUS_CARD)

    val settingsStyle: SettingsStyle get() = SettingsStyle.of(SETTINGS_STYLE.value)
}
