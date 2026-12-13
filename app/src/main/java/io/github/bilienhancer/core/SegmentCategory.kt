package io.github.bilienhancer.core

/** What the person wants done with the segments of one [SegmentCategory]. [key] is what the settings store. */
enum class SegmentMode(val key: String, val label: String) {
    SKIP("skip", "自动跳过"),
    MANUAL("manual", "手动跳过"),
    MARK("mark", "仅标记"),
    OFF("off", "关闭"),
    ;

    companion object {
        fun of(key: String?): SegmentMode? = entries.firstOrNull { it.key == key }
    }
}

private fun bar(rgb: Int): Int = (0xB3 shl 24) or rgb

/**
 * The BilibiliSponsorBlock categories this module handles on the timeline, in the order the settings list them.
 * [key] is the database's name for it, [color] the ARGB of its band on the progress bar, [solidColor] the opaque
 * accent color for dialogs/labels, and [defaultMode] what it does until the person chooses.
 */
enum class SegmentCategory(
    val key: String,
    val label: String,
    val color: Int,
    val defaultMode: SegmentMode,
    val solidColor: Int,
    val actions: List<String>,
    val minSkipDurationSec: Double = 0.0,
) {
    SPONSOR("sponsor", "恰饭", bar(0x00D400), SegmentMode.SKIP, 0xFF007800.toInt(), listOf("skip", "mute", "full"), 1.0),
    SELFPROMO("selfpromo", "自我推广", bar(0xFFFF00), SegmentMode.MARK, 0xFFBFBF35.toInt(), listOf("skip", "mute", "full")),
    INTERACTION("interaction", "三连提醒", bar(0xCC00FF), SegmentMode.MARK, 0xFF6C0087.toInt(), listOf("skip", "mute")),
    INTRO("intro", "片头", bar(0x00FFFF), SegmentMode.OFF, 0xFF008080.toInt(), listOf("skip", "mute")),
    OUTRO("outro", "片尾", bar(0x0202ED), SegmentMode.OFF, 0xFF000070.toInt(), listOf("skip", "mute")),
    PREVIEW("preview", "预览/回顾", bar(0x008FD6), SegmentMode.OFF, 0xFF005799.toInt(), listOf("skip", "mute")),
    FILLER("filler", "闲聊/题外话", bar(0x7300FF), SegmentMode.OFF, 0xFF2E0066.toInt(), listOf("skip", "mute")),
    MUSIC_OFFTOPIC("music_offtopic", "非音乐部分", bar(0xFF9900), SegmentMode.OFF, 0xFFA6634A.toInt(), listOf("skip")),
    PADDING("padding", "前黑/后黑", bar(0x7F7F7F), SegmentMode.OFF, 0xFF4D4D4D.toInt(), listOf("skip")),
    JUMPSCARE("jumpscare", "惊吓片段", bar(0xD32F2F), SegmentMode.OFF, 0xFF7F1D1D.toInt(), listOf("mute")),
    POI_HIGHLIGHT("poi_highlight", "精彩片段", bar(0xFF1684), SegmentMode.MANUAL, 0xFF9B044C.toInt(), listOf("poi")),
    ;

    companion object {
        fun of(key: String?): SegmentCategory? = entries.firstOrNull { it.key == key }
    }
}

/**
 * A label the database puts on a whole video (action `full`, segment 0 to 0) instead of a stretch of it, in the order
 * the page shows the first of them. [key] is the database's category name, and [gate] the
 * [SegmentCategory] whose mode decides whether it shows, null when it always does.
 */
enum class FullLabel(val key: String, val label: String, val gate: SegmentCategory?) {
    SPONSOR("sponsor", "恰饭", SegmentCategory.SPONSOR),
    SELFPROMO("selfpromo", "自我推广", SegmentCategory.SELFPROMO),
    EXCLUSIVE_ACCESS("exclusive_access", "独家访问/抢先体验", null),
    ;

    companion object {
        fun of(key: String?): FullLabel? = entries.firstOrNull { it.key == key }
    }
}
