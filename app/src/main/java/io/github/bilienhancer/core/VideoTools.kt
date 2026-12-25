package io.github.bilienhancer.core

private const val VIDEO_TOOLS_SEEK_WIDGET = "com.bilibili.playerbizcommonv2.widget.seek.v3.PlayerSeekWidget3"
private const val VIDEO_TOOLS_PLAYER_CONTAINER = "tv.danmaku.biliplayerv2.PlayerContainer"

/** Host-side receiver of passively captured video stream metadata, archive metadata, and player bindings. */
interface VideoObserver {
    fun onPlayView(info: CapturedPlayInfo)

    fun onViewMeta(meta: CapturedVideoMeta)

    fun onSeekBar(bar: Any, container: Any)

    /** The new page's player went one [step] on. */
    fun onProgress(step: Any)
}

val videoAiSummarySetting = BoolSetting(
    key = "video_ai_summary",
    title = "AI 视频总结",
    default = true,
)

object VideoTools {
    /** Set once by the host runtime before hooks install. Null until then, and rules are no-ops. */
    @Volatile var observer: VideoObserver? = null

    /** Whether the AI Video Summary entry and button are shown while [Features.VIDEO_TOOLS] is active. */
    val aiSummaryEnabled: Boolean get() = videoAiSummarySetting.value
}

/**
 * Passive read-only tap: parses [bytes] and notifies the observer, but always returns [bytes] unchanged. A malformed
 * reply or a throwing observer must never surface to [Router], which would permanently fail the feature.
 */
private fun <T : Any> observeReply(bytes: ByteArray, parse: (ByteArray) -> T?, notify: VideoObserver.(T) -> Unit): ByteArray {
    val obs = VideoTools.observer ?: return bytes
    try {
        parse(bytes)?.let { obs.notify(it) }
    } catch (_: Exception) {
        // Observation is best-effort; the wire bytes below are what matters.
    }
    return bytes
}

internal val videoTools = Feature(
    key = Features.VIDEO_TOOLS,
    title = "视频下载与数据",
    summary = "入口在视频简介，新版播放页在播放器「更多」里",
    category = Category.PLAYER,
    topic = Topic.PLAYER_DOWNLOAD,
    defaultOn = false,
    extraSettings = listOf(videoAiSummarySetting),
    rules = listOf(
        Rule.Moss("${Playerunite.SERVICE}/PlayViewUnite") { bytes ->
            observeReply(bytes, VideoToolsCodec::parsePlayViewUnite, VideoObserver::onPlayView)
        },
        Rule.Moss(
            "${Playerunite.PLAYURL_SERVICE}/PlayView",
            optional = true,
            prepare = { request ->
                val page = if (VideoTools.observer == null) null else VideoToolsCodec.parseLegacyPlayViewPage(request)
                if (page == null) null else Exchange(
                    request = request,
                    edit = { bytes ->
                        observeReply(bytes, { VideoToolsCodec.parseLegacyPlayView(it, page.aid, page.cid) }, VideoObserver::onPlayView)
                    },
                )
            },
        ) { it },
        Rule.Moss("${Viewunite.SERVICE}/View", optional = true) { bytes ->
            observeReply(bytes, VideoToolsCodec::parseViewReply, VideoObserver::onViewMeta)
        },
        Rule.Method(
            MethodRef(VIDEO_TOOLS_SEEK_WIDGET, "bindPlayerContainer", listOf(VIDEO_TOOLS_PLAYER_CONTAINER)),
            optional = true,
        ) { call ->
            val obs = VideoTools.observer ?: return@Method Outcome.Proceed
            obs.onSeekBar(checkNotNull(call.receiver), checkNotNull(call.args[0]))
            Outcome.Watched
        },
        newPlayerRule { step, _ -> VideoTools.observer?.onProgress(step) },
    ) + videoEntryRules,
)
