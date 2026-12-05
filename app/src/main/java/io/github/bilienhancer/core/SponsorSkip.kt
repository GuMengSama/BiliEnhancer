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
    title = "跳过恰饭片段",
    summary = "恰饭片段来自 BilibiliSponsorBlock 社区数据库，在进度条上显示为绿色，播放到时自动跳过。" +
        "往回拖进片段里则正常播放该片段。查询时只把 BV 号 SHA-256 的前 4 位十六进制字符发往 bsbsb.top，BV 号本身不会发出。",
    category = Category.AD,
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
