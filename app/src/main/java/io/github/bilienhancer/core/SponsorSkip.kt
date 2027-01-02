package io.github.bilienhancer.core

private const val SEEK_WIDGET = "com.bilibili.playerbizcommonv2.widget.seek.v3.PlayerSeekWidget3"
private const val PLAYER_CONTAINER = "tv.danmaku.biliplayerv2.PlayerContainer"
private const val FUNCTION_WIDGET = "tv.danmaku.biliplayerv2.widget.AbsFunctionWidget"

/** Moves the progress bar of the old page's small window, every second while the window is open. */
internal val oldWindowStep = MethodRef("com.bilibili.mini.player.common.panel.widget.MiniPlayerProgress\$a", "run")

/** The seek bar of the old vertical page starts when its video becomes the one that plays. */
internal val storyBarStart = MethodRef("com.bilibili.video.story.view.StorySeekBar", "onStart", listOf("int"))

/** The players of both video pages and their progress bars, which the host side watches and colors. */
interface Players {
    /** [bar] is a seek bar widget just bound to [container]. */
    fun seekBar(bar: Any, container: Any)

    /** True when [widget] is the function widget of the thin progress bar, which now shows. */
    fun functionWidget(widget: Any): Boolean

    /** The old page's small window is about to move its progress bar with [step]. */
    fun oldWindow(step: Any)

    /** The video of the vertical page's seek bar [bar] is about to play. */
    fun storyBar(bar: Any)

    /** The new page's player went one [step] on, to the progress bar state [state]. */
    fun progress(step: Any, state: Any)

    /** The new page's small window plays through [session]. */
    fun window(session: Any)

    /** The modifier for that window's progress bar instead of [modifier], null to leave it. */
    fun windowBar(modifier: Any): Any?

    /** The new page drew a progress bar on [scope], with its track at [track], or all over [scope] when null. */
    fun drawn(scope: Any, track: BarTrack?)

    /** The arguments to compose the new page's title with instead of [args], null to leave it. */
    fun titled(loader: ClassLoader, args: List<Any?>): List<Any?>?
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
    default = true,
)

val sponsorReportViewsSetting = BoolSetting(
    key = "sponsor_report_views",
    title = "回报跳过次数",
    summary = "计入片段提交者的贡献",
    default = true,
)

val sponsorAccountSetting = AccountSetting(
    key = "sponsor_private_user_id",
    title = "贡献者账号",
    summary = "贡献统计 · 用户名 · 私人 ID",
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
    summary = "跳过社区标记的恰饭、片头片尾等片段",
    category = Category.PLAYER,
    topic = Topic.PLAYER_SEGMENT,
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
        Rule.Method(oldWindowStep, optional = true) { call ->
            SponsorSkip.players?.oldWindow(checkNotNull(call.receiver))
            Outcome.Watched
        },
        Rule.Method(storyBarStart, optional = true) { call ->
            SponsorSkip.players?.storyBar(checkNotNull(call.receiver))
            Outcome.Watched
        },
        newPlayerRule { step, state -> SponsorSkip.players?.progress(step, state) },
    ) + newWindowRules(
        playing = { session -> SponsorSkip.players?.window(session) },
        marked = { modifier -> SponsorSkip.players?.windowBar(modifier) },
    ) + newBarRules { scope, track -> SponsorSkip.players?.drawn(scope, track) } + videoEntryRules,
)
