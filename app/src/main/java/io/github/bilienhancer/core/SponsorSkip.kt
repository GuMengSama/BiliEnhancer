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

val sponsorSkipPromptSetting = BoolSetting(
    key = "sponsor_skip_prompt",
    title = "跳过后显示撤销按钮",
    summary = "显示跳过的时长，5 秒内可撤销。关闭后仍保留手动跳过和空降提示。",
    default = true,
)

val sponsorReportViewsSetting = BoolSetting(
    key = "sponsor_report_views",
    title = "回报跳过次数",
    summary = "跳过片段后向空降助手回报一次观看，计入提交者的贡献统计。",
    default = true,
)

val sponsorAccountSetting = AccountSetting(
    key = "sponsor_private_user_id",
    title = "贡献者账号",
    summary = "查看贡献统计、设置用户名、管理私人 ID（可沿用其他平台的 ID）。",
)

object SponsorSkip {
    /** Set once by the host runtime before the hooks install. Null until then, and the rules do nothing. */
    @Volatile var players: Players? = null

    /** What the person chose for [category], its default until the config is read. */
    fun mode(category: SegmentCategory): SegmentMode =
        SegmentMode.of(sponsorCategories.value[category.key]) ?: category.defaultMode

    /** Differs from its last value, by identity, whenever any [mode] may have changed. */
    val modesStamp: Any get() = sponsorCategories.value

    /** Whether skipped segments report a view back to the primary server. */
    val reportViews: Boolean get() = sponsorReportViewsSetting.value
    val showUndo: Boolean get() = sponsorSkipPromptSetting.value

    /** Stored private contributor ID from remote preferences, empty if not yet generated. */
    val privateUserId: String get() = sponsorAccountSetting.value

    /** The [segments] to draw on the progress bar: every one whose category is not off, merged within each category. */
    fun marked(segments: List<Segment>): List<Segment> =
        mergeByCategory(segments.filter { mode(it.category) != SegmentMode.OFF })

    /** The [highlights] to draw on the progress bar: kept when `poi_highlight` is not off. */
    fun markedHighlights(highlights: List<Highlight>): List<Highlight> =
        if (mode(SegmentCategory.POI_HIGHLIGHT) != SegmentMode.OFF) highlights else emptyList()

    /** The [full] label to announce: null when there is none or its gating category is off. */
    fun shownLabel(full: FullLabel?): FullLabel? = full?.takeIf { label -> label.gate?.let { mode(it) != SegmentMode.OFF } ?: true }

    /** The [segments] to auto-skip: those of categories set to skip, joined across categories where they overlap or touch. */
    fun skippable(segments: List<Segment>): List<Segment> =
        mergeSegments(segments.filter { mode(it.category) == SegmentMode.SKIP })

    /** The [segments] to prompt for manual skipping: those of categories set to manual, joined across categories. */
    fun manual(segments: List<Segment>): List<Segment> =
        mergeSegments(segments.filter { mode(it.category) == SegmentMode.MANUAL })
}

internal val sponsorSkip = Feature(
    key = Features.SPONSOR_SKIP,
    tally = Tally.SKIPS,
    title = "空降助手",
    summary = "按分类标出、跳过或提示社区标记的恰饭、片头片尾等片段，支持查看、投票与提交。",
    category = Category.PLAYER,
    defaultOn = false,
    setting = sponsorCategories,
    extraSettings = listOf(sponsorSkipPromptSetting, sponsorReportViewsSetting, sponsorAccountSetting),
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
