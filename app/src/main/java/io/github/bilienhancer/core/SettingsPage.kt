package io.github.bilienhancer.core

/** One group of the in-app settings page: a category and the rows of its features. */
data class Section(val title: String, val rows: List<Row>)

sealed interface Row {
    val feature: Feature

    /** The feature's own switch. */
    data class Toggle(override val feature: Feature) : Row

    /** An [IntSetting], picked from its values. */
    data class Choice(override val feature: Feature, val setting: IntSetting) : Row

    /** A [LinesSetting], typed one entry per line. */
    data class Lines(override val feature: Feature, val setting: LinesSetting) : Row
}

/** The categories in order, empty ones left out. Each feature's switch is followed by the row of its setting. */
fun sections(features: List<Feature>): List<Section> =
    Category.entries.mapNotNull { category ->
        val rows = features.filter { it.category == category }.flatMap { feature ->
            listOf(Row.Toggle(feature)) + listOfNotNull(feature.setting?.let { rowOf(feature, it) })
        }
        Section(category.title, rows).takeIf { rows.isNotEmpty() }
    }

private fun rowOf(feature: Feature, setting: Setting): Row =
    when (setting) {
        is IntSetting -> Row.Choice(feature, setting)
        is LinesSetting -> Row.Lines(feature, setting)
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

    data class Text(override val key: String, val text: String) : Write

    companion object {
        /** Null for a key no feature or setting owns, for a [value] of the wrong type, and for an int outside [IntSetting.values]. */
        fun parse(features: List<Feature>, key: String, value: Any?): Write? {
            if (features.any { it.key == key }) return (value as? Boolean)?.let { Flag(key, it) }
            val setting = features.firstNotNullOfOrNull { f -> f.setting?.takeIf { it.key == key } } ?: return null
            return when (setting) {
                is IntSetting -> (value as? Int)?.takeIf { it in setting.values }?.let { Number(key, it) }
                is LinesSetting -> (value as? String)?.let { Text(key, it) }
            }
        }
    }
}

/** The module app's answer to a put. [reason] says why it was not [saved]. */
data class PutResult(val saved: Boolean, val reason: String? = null)
