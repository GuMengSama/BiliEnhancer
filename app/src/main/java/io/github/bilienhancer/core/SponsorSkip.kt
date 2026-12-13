package io.github.bilienhancer.core

private const val SEEK_WIDGET = "com.bilibili.playerbizcommonv2.widget.seek.v3.PlayerSeekWidget3"
private const val PLAYER_CONTAINER = "tv.danmaku.biliplayerv2.PlayerContainer"
private const val FUNCTION_WIDGET = "tv.danmaku.biliplayerv2.widget.AbsFunctionWidget"

/** The player's own seek bars and the thin bar under the video, which the host side colors and watches. */
interface Players {
    /** [bar] is a seek bar widget just bound to [container]. */
    fun seekBar(bar: Any, container: Any)

    /** True when [widget] is the function widget of the thin progress bar, which now shows. */
    fun functionWidget(widget: Any): Boolean
}

private val sponsorCategories = ModesSetting(
    "sponsor_categories",
    "片段分类",
    SegmentCategory.entries.map { ChoiceOption(it.key, it.label) },
    SegmentMode.entries.map { ChoiceOption(it.key, it.label) },
    SegmentCategory.entries.associate { it.key to it.defaultMode.key },
)

object SponsorSkip {
    /** Set once by the host runtime before the hooks install. Null until then, and the rules do nothing. */
    @Volatile var players: Players? = null

    /** What the person chose for [category], its default until the config is read. */
    fun mode(category: SegmentCategory): SegmentMode =
        SegmentMode.of(sponsorCategories.value[category.key]) ?: category.defaultMode

    /** Differs from its last value, by identity, whenever any [mode] may have changed. */
    val modesStamp: Any get() = sponsorCategories.value

    /** The [segments] to draw on the progress bar: every one whose category is not off. */
    fun marked(segments: List<Segment>): List<Segment> = segments.filter { mode(it.category) != SegmentMode.OFF }

    /** The [full] label to announce: null when there is none or its gating category is off. */
    fun shownLabel(full: FullLabel?): FullLabel? = full?.takeIf { label -> label.gate?.let { mode(it) != SegmentMode.OFF } ?: true }

    /** The [segments] to skip: those of categories set to skip, joined across categories where they overlap or touch. */
    fun skippable(segments: List<Segment>): List<Segment> =
        mergeSegments(segments.filter { mode(it.category) == SegmentMode.SKIP })
}

internal val sponsorSkip = Feature(
    key = Features.SPONSOR_SKIP,
    tally = Tally.SKIPS,
    title = "空降助手",
    summary = "按分类标出并跳过社区标记的恰饭、片头片尾等片段，查询仅发哈希前缀。",
    category = Category.PLAYER,
    defaultOn = false,
    setting = sponsorCategories,
    rules = listOf(
        Rule.Method(MethodRef(SEEK_WIDGET, "bindPlayerContainer", listOf(PLAYER_CONTAINER))) { call ->
            val players = SponsorSkip.players ?: return@Method Outcome.Proceed
            players.seekBar(checkNotNull(call.receiver), checkNotNull(call.args[0]))
            Outcome.Watched
        },
        Rule.Method(MethodRef(FUNCTION_WIDGET, "onWidgetShow")) { call ->
            if (SponsorSkip.players?.functionWidget(checkNotNull(call.receiver)) == true) Outcome.Watched else Outcome.Proceed
        },
    ),
)
