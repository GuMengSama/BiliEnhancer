package io.github.bilienhancer.core

/** What the person wants done with the segments of one [SegmentCategory]. [key] is what the settings store. */
enum class SegmentMode(val key: String, val label: String) {
    SKIP("skip", "自动跳过"),
    MARK("mark", "仅标记"),
    OFF("off", "关闭"),
    ;

    companion object {
        fun of(key: String?): SegmentMode? = entries.firstOrNull { it.key == key }
    }
}

private fun bar(rgb: Int): Int = (0xB3 shl 24) or rgb

/**
 * The BilibiliSponsorBlock categories this module handles, in the order the settings list them. [key] is the
 * database's name for it, [color] the ARGB of its band on the progress bar (the plugin's own category color), and
 * [defaultMode] what it does until the person chooses.
 */
enum class SegmentCategory(val key: String, val label: String, val color: Int, val defaultMode: SegmentMode) {
    SPONSOR("sponsor", "恰饭", bar(0x00D400), SegmentMode.SKIP),
    SELFPROMO("selfpromo", "自我推广", bar(0xFFFF00), SegmentMode.MARK),
    INTERACTION("interaction", "三连提醒", bar(0xCC00FF), SegmentMode.MARK),
    INTRO("intro", "片头", bar(0x00FFFF), SegmentMode.OFF),
    OUTRO("outro", "片尾", bar(0x0202ED), SegmentMode.OFF),
    PREVIEW("preview", "预览/回顾", bar(0x008FD6), SegmentMode.OFF),
    FILLER("filler", "闲聊/题外话", bar(0x7300FF), SegmentMode.OFF),
    MUSIC_OFFTOPIC("music_offtopic", "非音乐部分", bar(0xFF9900), SegmentMode.OFF),
    ;

    companion object {
        fun of(key: String?): SegmentCategory? = entries.firstOrNull { it.key == key }
    }
}

/**
 * A label the database puts on a whole video (action `full`, segment 0 to 0) instead of a stretch of it, in the order
 * the page shows the first of them. [key] is the database's category name, [color] the ARGB of its pill, and [gate] the
 * [SegmentCategory] whose mode decides whether it shows, null when it always does.
 */
enum class FullLabel(val key: String, val label: String, val color: Int, val gate: SegmentCategory?) {
    SPONSOR("sponsor", "恰饭", SegmentCategory.SPONSOR.color, SegmentCategory.SPONSOR),
    SELFPROMO("selfpromo", "自我推广", SegmentCategory.SELFPROMO.color, SegmentCategory.SELFPROMO),
    EXCLUSIVE_ACCESS("exclusive_access", "独家访问/抢先体验", bar(0x008A5C), null),
    ;

    companion object {
        fun of(key: String?): FullLabel? = entries.firstOrNull { it.key == key }
    }
}
