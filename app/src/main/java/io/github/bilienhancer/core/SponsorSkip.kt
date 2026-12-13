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

object SponsorSkip {
    /** Set once by the host runtime before the hooks install. Null until then, and the rules do nothing. */
    @Volatile var players: Players? = null
}

internal val sponsorSkip = Feature(
    key = Features.SPONSOR_SKIP,
    tally = Tally.SKIPS,
    title = "跳过恰饭片段",
    summary = "标绿并自动跳过社区标记的恰饭片段，查询仅发哈希前缀。",
    category = Category.PLAYER,
    defaultOn = false,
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
