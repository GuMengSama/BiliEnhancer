package io.github.bilienhancer.core

/** One group of the settings page: a category and the rows of its features. */
data class Section(val category: Category, val rows: List<Row>) {
    val title: String get() = category.title

    val summary: String get() = category.summary

    /** The features with a switch, which the category's enabled count is over. An [Feature.alwaysOn] feature has none. */
    val switchable: List<Feature> get() = rows.mapNotNull { (it as? Row.Toggle)?.feature }

    /** Every feature with a row here, switch or not. */
    val features: List<Feature> get() = rows.map { it.feature }.distinct()
}

sealed interface Row {
    val feature: Feature

    /** The feature's own switch. */
    data class Toggle(override val feature: Feature) : Row

    /** An [IntSetting], picked from its values. */
    data class Choice(override val feature: Feature, val setting: IntSetting) : Row

    /** A [LinesSetting], typed one entry per line. */
    data class Lines(override val feature: Feature, val setting: LinesSetting) : Row

    /** A [MultiChoiceSetting], toggled from its options. */
    data class MultiChoice(override val feature: Feature, val setting: MultiChoiceSetting) : Row

    /** A [ModesSetting], one mode picked per item. */
    data class Modes(override val feature: Feature, val setting: ModesSetting) : Row

    /** A [BoolSetting], switched on or off under its parent feature. */
    data class Bool(override val feature: Feature, val setting: BoolSetting) : Row

    /** A [VisualSetting], edited on its own page. */
    data class Visual(override val feature: Feature, val setting: VisualSetting) : Row

    /** An [AccountSetting], managed in a contributor account dialog. */
    data class Account(override val feature: Feature, val setting: AccountSetting) : Row
}

/** One top-level group of category entries on a settings index page. */
data class SectionGroup(val group: CategoryGroup, val sections: List<Section>) {
    val title: String get() = group.title
}

/** One category's section in order, or null when [features] has none in [category]. */
fun section(features: List<Feature>, category: Category): Section? {
    val rows = features.filter { it.category == category }.flatMap { feature ->
        listOfNotNull(Row.Toggle(feature).takeUnless { feature.alwaysOn }) + feature.allSettings.map { rowOf(feature, it) }
    }
    return Section(category, rows).takeIf { rows.isNotEmpty() }
}

/** The categories in order, empty ones left out. Each feature's switch, if it has one, is followed by the row of its setting. */
fun sections(features: List<Feature>): List<Section> =
    Category.entries.mapNotNull { section(features, it) }

/** The non-empty category groups in [CategoryGroup] order, each holding its non-empty [Section]s in [Category] order. */
fun sectionGroups(features: List<Feature>): List<SectionGroup> {
    val all = sections(features)
    return CategoryGroup.entries.mapNotNull { group ->
        all.filter { it.category.group == group }.takeIf { it.isNotEmpty() }?.let { SectionGroup(group, it) }
    }
}

fun categoryByName(name: String?): Category? =
    Category.entries.firstOrNull { it.name == name }

fun categorySummary(enabledCount: Int?, totalCount: Int): String =
    if (enabledCount == null) "共 $totalCount 项" else "已开启 $enabledCount / $totalCount 项"

fun inAppCategorySummary(category: Category, enabledCount: Int, totalCount: Int): String =
    if (enabledCount > 0) "已开 $enabledCount/$totalCount · ${category.summary}" else category.summary

private fun rowOf(feature: Feature, setting: Setting): Row =
    when (setting) {
        is IntSetting -> Row.Choice(feature, setting)
        is LinesSetting -> Row.Lines(feature, setting)
        is MultiChoiceSetting -> Row.MultiChoice(feature, setting)
        is ModesSetting -> Row.Modes(feature, setting)
        is BoolSetting -> Row.Bool(feature, setting)
        is VisualSetting -> Row.Visual(feature, setting)
        is AccountSetting -> Row.Account(feature, setting)
    }

/** "未选择" or "已选 N 项：前 3 项…". */
fun multiChoiceSummary(setting: MultiChoiceSetting, text: String?): String {
    val selected = setting.parse(text)
    if (selected.isEmpty()) return "未选择"
    val labels = setting.options.mapNotNull { option -> option.label.takeIf { option.key in selected } }
    val head = labels.take(3).joinToString("、")
    val suffix = if (labels.size > 3) "…" else ""
    return "已选 ${labels.size} 项：$head$suffix"
}

/** The items grouped under the mode they have, as "自动跳过：恰饭 · 仅标记：自我推广". Items on the last mode, which is off, are left out, and "全部关闭" says there are none. */
fun modesSummary(setting: ModesSetting, text: String?): String {
    val chosen = setting.parse(text)
    val groups = setting.modes.dropLast(1).mapNotNull { mode ->
        val labels = setting.items.filter { chosen[it.key] == mode.key }.map { it.label }
        "${mode.label}：${labels.joinToString("、")}".takeIf { labels.isNotEmpty() }
    }
    return if (groups.isEmpty()) "全部关闭" else groups.joinToString(" · ")
}

/** "未设置" or "3 个", then "，第 2、5 行正则无效" when [text] has lines the setting rejects. */
fun linesSummary(setting: LinesSetting, text: String?): String {
    val count = LinesSetting.parse(text).size
    val invalid = setting.invalidLines(text.orEmpty())
    return (if (count == 0) "未设置" else "$count 个") + if (invalid.isEmpty()) "" else "，第 ${invalid.joinToString("、")} 行正则无效"
}

/** What the host asks the module app to save, already checked against the features. */
sealed interface Write {
    val key: String

    data class Flag(override val key: String, val on: Boolean) : Write

    data class Number(override val key: String, val value: Int) : Write

    data class Text(override val key: String, val text: String, val onlyIfUnset: Boolean = false) : Write

    companion object {
        /** Null for a key no feature or [Appearance] setting owns, for a [value] of the wrong type, and for an int outside [IntSetting.values]. */
        fun parse(features: List<Feature>, key: String, value: Any?): Write? {
            if (features.any { it.key == key }) return (value as? Boolean)?.let { Flag(key, it) }
            val setting = features.firstNotNullOfOrNull { f -> f.allSettings.firstOrNull { it.key == key } }
                ?: Appearance.all.firstOrNull { it.key == key }
                ?: return null
            return when (setting) {
                is IntSetting -> (value as? Int)?.takeIf { it in setting.values }?.let { Number(key, it) }
                is BoolSetting -> (value as? Boolean)?.let { Flag(key, it) }
                is LinesSetting -> (value as? String)?.let { Text(key, it) }
                is MultiChoiceSetting -> (value as? String)?.let { Text(key, it) }
                is ModesSetting -> (value as? String)?.let { Text(key, it) }
                is VisualSetting -> (value as? String)?.let { Text(key, it) }
                is AccountSetting -> (value as? String)?.trim()?.takeIf(SponsorContributor::isStorableUserId)?.let { Text(key, it) }
            }
        }
    }
}

/** The module app's answer to a put. [reason] says why it was not [saved]. [kept] is the value left in place. */
data class PutResult(val saved: Boolean, val reason: String? = null, val kept: String? = null)
