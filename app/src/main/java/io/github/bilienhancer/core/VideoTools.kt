package io.github.bilienhancer.core

private const val VIDEO_TOOLS_SEEK_WIDGET = "com.bilibili.playerbizcommonv2.widget.seek.v3.PlayerSeekWidget3"
private const val VIDEO_TOOLS_PLAYER_CONTAINER = "tv.danmaku.biliplayerv2.PlayerContainer"

/** Host-side receiver of passively captured video stream metadata, archive metadata, and player bindings. */
interface VideoObserver {
    fun onPlayView(info: CapturedPlayInfo)

    fun onViewMeta(meta: CapturedVideoMeta)

    fun onSeekBar(bar: Any, container: Any)
}

val videoAiSummarySetting = BoolSetting(
    key = "video_ai_summary",
    title = "AI 视频总结",
    summary = "在视频简介与「视频数据」弹窗内提供 AI 总结入口，调用官方接口拉取摘要与分段大纲。",
    default = true,
)

object VideoTools {
    /** Set once by the host runtime before hooks install. Null until then, and rules are no-ops. */
    @Volatile var observer: VideoObserver? = null

    /** Whether the AI Video Summary entry and button are shown while [Features.VIDEO_TOOLS] is active. */
    val aiSummaryEnabled: Boolean get() = videoAiSummarySetting.value
}

internal val videoTools = Feature(
    key = Features.VIDEO_TOOLS,
    title = "视频下载与数据",
    summary = "在视频简介添加「视频数据」「下载视频」与「AI 总结」入口，支持封面保存、码率统计与最高 8K 混流导出 MP4。",
    category = Category.PLAYER,
    defaultOn = false,
    extraSettings = listOf(videoAiSummarySetting),
    rules = listOf(
        Rule.Moss("${Playerunite.SERVICE}/PlayViewUnite") { bytes ->
            VideoTools.observer?.let { obs ->
                VideoToolsCodec.parsePlayViewUnite(bytes)?.let(obs::onPlayView)
            }
            bytes
        },
        Rule.Moss("${Playerunite.PLAYURL_SERVICE}/PlayView", optional = true) { bytes ->
            VideoTools.observer?.let { obs ->
                VideoToolsCodec.parsePlayViewUnite(bytes)?.let(obs::onPlayView)
            }
            bytes
        },
        Rule.Moss("${Viewunite.SERVICE}/View", optional = true) { bytes ->
            VideoTools.observer?.let { obs ->
                VideoToolsCodec.parseViewReply(bytes)?.let(obs::onViewMeta)
            }
            bytes
        },
        Rule.Method(
            MethodRef(VIDEO_TOOLS_SEEK_WIDGET, "bindPlayerContainer", listOf(VIDEO_TOOLS_PLAYER_CONTAINER)),
            optional = true,
        ) { call ->
            val obs = VideoTools.observer ?: return@Method Outcome.Proceed
            obs.onSeekBar(checkNotNull(call.receiver), checkNotNull(call.args[0]))
            Outcome.Watched
        },
    ),
)
