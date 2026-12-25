package io.github.bilienhancer.core

import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.TreeMap
import org.json.JSONArray
import org.json.JSONObject

/** One DASH video stream parsed from either a gRPC `PlayViewUniteReply` or a web `playurl` JSON reply. */
data class VideoStreamInfo(
    val quality: Int,
    val description: String,
    val format: String,
    val bandwidth: Long,
    val width: Int,
    val height: Int,
    val codecId: Int,
    val frameRate: String,
    val sizeBytes: Long,
    val baseUrl: String,
    val backupUrls: List<String> = emptyList(),
    val audioId: Int = 0,
) {
    val allUrls: List<String>
        get() = buildList {
            if (baseUrl.isNotBlank()) add(baseUrl)
            backupUrls.forEach { if (it.isNotBlank() && it !in this) add(it) }
        }
}

/** One DASH audio stream parsed from either a gRPC `PlayViewUniteReply` or a web `playurl` JSON reply. */
data class AudioStreamInfo(
    val id: Int,
    val bandwidth: Long,
    val codecId: Int,
    val sizeBytes: Long,
    val baseUrl: String,
    val backupUrls: List<String> = emptyList(),
    val label: String = VideoToolsCodec.audioTierLabel(id),
) {
    val allUrls: List<String>
        get() = buildList {
            if (baseUrl.isNotBlank()) add(baseUrl)
            backupUrls.forEach { if (it.isNotBlank() && it !in this) add(it) }
        }
}

/** Passively captured stream metadata from `PlayViewUnite` / `PlayView` protobuf wire bytes. */
data class CapturedPlayInfo(
    val aid: Long,
    val cid: Long,
    val selectedQuality: Int,
    val selectedCodecId: Int,
    val format: String,
    val durationMs: Long,
    val selectedVideo: VideoStreamInfo?,
    val selectedAudio: AudioStreamInfo?,
    val videos: List<VideoStreamInfo>,
    val audios: List<AudioStreamInfo>,
)

/** One part entry in a multi-P video (`ViewUgcAny.pages` or `/x/web-interface/view` `data.pages`). */
data class VideoPartInfo(
    val cid: Long,
    val page: Int,
    val part: String,
)

/** Passively captured or fetched video metadata from `Viewunite/View` or `/x/web-interface/view`. */
data class CapturedVideoMeta(
    val aid: Long,
    val cid: Long,
    val bvid: String,
    val title: String,
    val coverUrl: String,
    val upMid: Long,
    val parts: List<VideoPartInfo> = emptyList(),
) {
    /** Returns the part info for [targetCid] only when this video has multiple parts. */
    fun multiPartFor(targetCid: Long): VideoPartInfo? =
        if (parts.size > 1 && targetCid > 0L) parts.firstOrNull { it.cid == targetCid } else null
}

/** Whether a [DownloadOption] has a muxable AAC audio track, no audio track at all, or only non-MP4 audio formats. */
enum class DownloadAudioState {
    COMPATIBLE,
    NO_AUDIO,
    UNSUPPORTED_FORMAT,
}

/** One selectable DASH video+audio download tier presented in the download dialog. */
data class DownloadOption(
    val qn: Int,
    val description: String,
    val codecId: Int,
    val width: Int,
    val height: Int,
    val bandwidth: Long,
    val frameRate: String,
    val sizeBytes: Long,
    val videoUrls: List<String>,
    val audioUrls: List<String>,
    val audioLabel: String,
    val audioBandwidth: Long,
    val audioState: DownloadAudioState = if (audioUrls.isNotEmpty()) DownloadAudioState.COMPATIBLE else DownloadAudioState.NO_AUDIO,
)

data class AiSummaryPart(
    val timestampSec: Long,
    val content: String,
)

data class AiSummarySection(
    val title: String,
    val timestampSec: Long,
    val parts: List<AiSummaryPart>,
)

data class AiSummaryResult(
    val summary: String,
    val sections: List<AiSummarySection>,
)

sealed interface AiSummaryOutcome {
    data class Success(val result: AiSummaryResult) : AiSummaryOutcome
    data class Unavailable(val reason: String) : AiSummaryOutcome
    data class Error(val message: String) : AiSummaryOutcome
}

/** Pure-JVM Bilibili WBI query signer (matches web-interface/nav mixin key derivation). */
object WbiSigner {
    private val MIXIN_KEY_ENC_TAB = intArrayOf(
        46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
        27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
        37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
        22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52,
    )

    fun extractKey(url: String): String? =
        url.substringAfterLast('/', "").substringBefore('.').takeIf { it.isNotEmpty() }

    fun mixinKey(imgUrl: String, subUrl: String): String? {
        val img = extractKey(imgUrl) ?: return null
        val sub = extractKey(subUrl) ?: return null
        val raw = img + sub
        val mixed = buildString(32) {
            for (idx in MIXIN_KEY_ENC_TAB) {
                if (idx < raw.length && length < 32) append(raw[idx])
            }
        }
        return mixed.takeIf { it.length == 32 }
    }

    fun parseMixinKeyFromNav(navJson: String): String? {
        val wbiImg = runCatching { JSONObject(navJson) }.getOrNull()
            ?.optJSONObject("data")
            ?.optJSONObject("wbi_img")
            ?: return null
        return mixinKey(wbiImg.optString("img_url"), wbiImg.optString("sub_url"))
    }

    fun signQuery(params: Map<String, String>, mixinKey: String, wtsSec: Long): String {
        val sorted = TreeMap<String, String>(params)
        sorted["wts"] = wtsSec.toString()
        val queryWithoutSign = sorted.entries.joinToString("&") { (k, v) ->
            val clean = v.filterNot { it in "!'()*" }
            "${encodeRfc3986(k)}=${encodeRfc3986(clean)}"
        }
        val wRid = md5Hex(queryWithoutSign + mixinKey)
        return "$queryWithoutSign&w_rid=$wRid"
    }

    private fun encodeRfc3986(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20").replace("%7E", "~")

    /** Whether a WBI reply's numeric `code` is `-403` / `-352`, meaning the mixin key is stale or the signature was rejected. */
    fun isSignatureRejected(json: String): Boolean {
        val code = runCatching { JSONObject(json) }.getOrNull()?.optInt("code", 0) ?: return false
        return code == -403 || code == -352
    }

    private fun md5Hex(input: String): String =
        MessageDigest.getInstance("MD5")
            .digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

/** Pure-JVM codecs and formatting helpers for video stats, cover, DASH download, and AI summary. */
object VideoToolsCodec {
    /** DASH + HDR + 4K + Dolby Audio + Dolby Vision + 8K + AV1 capability flags. */
    const val MAX_FNVAL = 16 or 64 or 128 or 256 or 512 or 1024 or 2048
    const val MAX_QN = 127

    private const val AUDIO_ID_DOLBY = 30250
    private const val AUDIO_ID_FLAC = 30251
    private val NON_AAC_AUDIO_CODECS = setOf(3, 5, 6)
    private const val VIEW_UGC_ANY_PAGES = 5
    private const val PAGE_CID = 1
    private const val PAGE_PART = 2
    private const val DOLBY_VISION_MIN_MUXER_SDK = 33
    private const val AV1_MIN_MUXER_SDK = 34

    private val BVID_REGEX = Regex("""BV1[a-zA-Z0-9]{9}""")
    private val AID_URI_REGEX = Regex("""(?i)(?:^|[^a-z0-9])av([0-9]+)""")

    private val DEADLINE_REGEX = Regex("""[?&]deadline=(\d+)""")
    private const val DEADLINE_MARGIN_SEC = 5L

    private val QUALITY_NAMES = mapOf(
        127 to "8K 超高清",
        126 to "杜比视界",
        129 to "HDR Vivid",
        125 to "HDR 真彩",
        120 to "4K 超清",
        116 to "1080P 60帧",
        112 to "1080P 高码率",
        80 to "1080P 高清",
        74 to "720P 60帧",
        64 to "720P 高清",
        32 to "480P 清晰",
        16 to "360P 流畅",
    )

    private val MIME_BY_EXTENSION = mapOf(
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "png" to "image/png",
        "webp" to "image/webp",
        "gif" to "image/gif",
    )

    /** Passively parses a `playerunite.v1.PlayViewUniteReply`; null on any malformed (including nested) bytes. */
    fun parsePlayViewUnite(bytes: ByteArray): CapturedPlayInfo? = parsePlayView(bytes, hasPlayArc = true)

    /** Extracts `(aid, cid)` from a legacy `playurl.v1.PlayViewReq`; null when missing or malformed. */
    fun parseLegacyPlayViewPage(bytes: ByteArray): VideoPage? {
        if (bytes.isEmpty()) return null
        return runCatching {
            val req = ProtoMessage.parse(bytes)
            val aid = req.varint(Playerunite.VideoVod.AID) ?: 0L
            val cid = req.varint(Playerunite.VideoVod.CID) ?: 0L
            if (aid > 0L && cid > 0L) VideoPage(aid, cid) else null
        }.getOrNull()
    }

    /**
     * Passively parses a legacy `playurl.v1.PlayViewReply`. Its field 1 shares the `VodInfo` layout, while field 6 is
     * `Event` rather than `PlayArc`, so callers supply [aid] and [cid] captured from the matching request.
     */
    fun parseLegacyPlayView(bytes: ByteArray, aid: Long = 0L, cid: Long = 0L): CapturedPlayInfo? =
        parsePlayView(bytes, hasPlayArc = false, fallbackAid = aid, fallbackCid = cid)

    private fun parsePlayView(bytes: ByteArray, hasPlayArc: Boolean, fallbackAid: Long = 0L, fallbackCid: Long = 0L): CapturedPlayInfo? {
        if (bytes.isEmpty()) return null
        // Nested messages scan lazily on access, so the whole decode must sit inside the guard.
        return runCatching { decodePlayView(ProtoMessage.parse(bytes), hasPlayArc, fallbackAid, fallbackCid) }.getOrNull()
    }

    private fun decodePlayView(
        reply: ProtoMessage,
        hasPlayArc: Boolean,
        fallbackAid: Long = 0L,
        fallbackCid: Long = 0L,
    ): CapturedPlayInfo? {
        val vod = reply.message(Playerunite.PlayViewUniteReply.VOD_INFO) ?: return null
        val playArc = if (hasPlayArc) reply.message(Playerunite.PlayViewUniteReply.PLAY_ARC) else null

        val aid = playArc?.varint(Playerunite.PlayArc.AID) ?: fallbackAid
        val cid = playArc?.varint(Playerunite.PlayArc.CID) ?: fallbackCid
        val selectedQuality = vod.varint(Playerunite.VodInfo.QUALITY)?.toInt() ?: 0
        val selectedCodec = vod.varint(Playerunite.VodInfo.VIDEO_CODECID)?.toInt() ?: 0
        val format = vod.string(Playerunite.VodInfo.FORMAT).orEmpty()
        val durationMs = vod.varint(Playerunite.VodInfo.TIMELENGTH)
            ?: playArc?.varint(Playerunite.PlayArc.DURATION_MS)
            ?: playArc?.varint(Playerunite.PlayArc.DURATION)?.times(1000L)
            ?: 0L

        val videos = ArrayList<VideoStreamInfo>()
        for (stream in vod.messages(Playerunite.VodInfo.STREAM_LIST)) {
            val info = stream.message(Playerunite.Stream.STREAM_INFO)
            val qn = info?.varint(Playerunite.StreamInfo.QUALITY)?.toInt() ?: 0
            val desc = info?.string(Playerunite.StreamInfo.NEW_DESCRIPTION)?.takeIf { it.isNotBlank() }
                ?: info?.string(Playerunite.StreamInfo.DESCRIPTION)?.takeIf { it.isNotBlank() }
                ?: info?.string(Playerunite.StreamInfo.DISPLAY_DESC)?.takeIf { it.isNotBlank() }
                ?: qualityLabel(qn)
            val fmt = info?.string(Playerunite.StreamInfo.FORMAT).orEmpty()

            stream.message(Playerunite.Stream.DASH_VIDEO)?.let { dash ->
                videos.add(parseDashVideo(dash, qn, desc, fmt))
            }
            stream.message(Playerunite.Stream.MULTI_DASH_VIDEO)
                ?.messages(Playerunite.MultiDashVideo.DASH_VIDEOS)
                ?.forEach { dash -> videos.add(parseDashVideo(dash, qn, desc, fmt)) }
        }

        val audios = ArrayList<AudioStreamInfo>()
        for (audio in vod.messages(Playerunite.VodInfo.DASH_AUDIO)) {
            audios.add(parseDashItem(audio))
        }
        vod.message(Playerunite.VodInfo.DOLBY)?.messages(Playerunite.DolbyItem.AUDIO)?.forEach {
            audios.add(parseDashItem(it, fallbackLabel = "杜比全景声"))
        }
        vod.message(Playerunite.VodInfo.LOSS_LESS_ITEM)?.message(Playerunite.LossLessItem.AUDIO)?.let {
            audios.add(parseDashItem(it, fallbackLabel = "Hi-Res 无损"))
        }

        if (videos.isEmpty() && audios.isEmpty()) return null

        val selectedVideo = pickSelectedVideo(videos, selectedQuality, selectedCodec)
        val selectedAudio = pickSelectedAudio(audios, selectedVideo?.audioId ?: 0)
        return CapturedPlayInfo(
            aid = aid,
            cid = cid,
            selectedQuality = selectedQuality.takeIf { it > 0 } ?: selectedVideo?.quality ?: 0,
            selectedCodecId = selectedCodec.takeIf { it > 0 } ?: selectedVideo?.codecId ?: 0,
            format = format.ifBlank { selectedVideo?.format.orEmpty() },
            durationMs = durationMs,
            selectedVideo = selectedVideo,
            selectedAudio = selectedAudio,
            videos = videos,
            audios = audios,
        )
    }

    private fun parseDashVideo(dash: ProtoMessage, qn: Int, desc: String, fmt: String): VideoStreamInfo =
        VideoStreamInfo(
            quality = qn,
            description = desc,
            format = fmt,
            bandwidth = dash.varint(Playerunite.DashVideo.BANDWIDTH) ?: 0L,
            width = dash.varint(Playerunite.DashVideo.WIDTH)?.toInt() ?: 0,
            height = dash.varint(Playerunite.DashVideo.HEIGHT)?.toInt() ?: 0,
            codecId = dash.varint(Playerunite.DashVideo.CODECID)?.toInt() ?: 0,
            frameRate = dash.string(Playerunite.DashVideo.FRAME_RATE).orEmpty(),
            sizeBytes = dash.varint(Playerunite.DashVideo.SIZE) ?: 0L,
            baseUrl = dash.string(Playerunite.DashVideo.BASE_URL).orEmpty(),
            backupUrls = dash.strings(Playerunite.DashVideo.BACKUP_URL),
            audioId = dash.varint(Playerunite.DashVideo.AUDIO_ID)?.toInt() ?: 0,
        )

    private fun parseDashItem(item: ProtoMessage, fallbackLabel: String? = null): AudioStreamInfo {
        val id = item.varint(Playerunite.DashItem.ID)?.toInt() ?: 0
        return AudioStreamInfo(
            id = id,
            bandwidth = item.varint(Playerunite.DashItem.BANDWIDTH) ?: 0L,
            codecId = item.varint(Playerunite.DashItem.CODECID)?.toInt() ?: 0,
            sizeBytes = item.varint(Playerunite.DashItem.SIZE) ?: 0L,
            baseUrl = item.string(Playerunite.DashItem.BASE_URL).orEmpty(),
            backupUrls = item.strings(Playerunite.DashItem.BACKUP_URL),
            label = fallbackLabel ?: audioTierLabel(id),
        )
    }

    /**
     * Reconciles passively captured [CapturedPlayInfo] with the player's actual live stream selection.
     *
     * Bilibili's initial `PlayViewUnite` reply often carries `VodInfo.quality = 32` (480P portrait preload default)
     * while returning all tiers in `stream_list`; the player core then picks the real stream locally without another
     * RPC. Matching against [liveQuality], [liveAudioId], and the live tracker URLs surfaces the actual playing stream
     * (including exact codec when multiple codecs share a QN).
     */
    fun applyLiveSelection(
        play: CapturedPlayInfo,
        liveQuality: Int = 0,
        liveAudioId: Int = 0,
        liveVideoUrl: String = "",
        liveAudioUrl: String = "",
    ): CapturedPlayInfo {
        if (liveQuality <= 0 && liveAudioId <= 0 && liveVideoUrl.isBlank() && liveAudioUrl.isBlank()) return play

        val resolvedVideo = when {
            liveQuality > 0 -> {
                val atQuality = play.videos.filter { it.quality == liveQuality }
                matchStreamByUrl(atQuality, liveVideoUrl) { it.allUrls }
                    ?: atQuality.firstOrNull { play.selectedCodecId > 0 && it.codecId == play.selectedCodecId }
                    ?: atQuality.firstOrNull()
            }
            liveVideoUrl.isNotBlank() -> matchStreamByUrl(play.videos, liveVideoUrl) { it.allUrls } ?: play.selectedVideo
            else -> play.selectedVideo
        }

        val resolvedAudio = when {
            liveAudioId > 0 -> {
                val atAudio = play.audios.filter { it.id == liveAudioId }
                matchStreamByUrl(atAudio, liveAudioUrl) { it.allUrls }
                    ?: atAudio.firstOrNull()
                    ?: matchStreamByUrl(play.audios, liveAudioUrl) { it.allUrls }
            }
            liveAudioUrl.isNotBlank() -> {
                matchStreamByUrl(play.audios, liveAudioUrl) { it.allUrls }
                    ?: pickSelectedAudio(play.audios, resolvedVideo?.audioId ?: 0)
            }
            resolvedVideo != null && resolvedVideo !== play.selectedVideo -> {
                pickSelectedAudio(play.audios, resolvedVideo.audioId)
            }
            else -> play.selectedAudio
        }

        val effectiveQuality = when {
            liveQuality > 0 -> liveQuality
            resolvedVideo != null -> resolvedVideo.quality
            else -> play.selectedQuality
        }
        val effectiveCodec = when {
            resolvedVideo != null -> resolvedVideo.codecId
            liveQuality > 0 -> 0
            else -> play.selectedCodecId
        }
        val effectiveFormat = when {
            resolvedVideo != null -> resolvedVideo.format
            liveQuality > 0 -> ""
            else -> play.format
        }
        return play.copy(
            selectedQuality = effectiveQuality,
            selectedCodecId = effectiveCodec,
            format = effectiveFormat,
            selectedVideo = resolvedVideo,
            selectedAudio = resolvedAudio,
        )
    }

    private fun <T> matchStreamByUrl(items: List<T>, liveUrl: String, urlsOf: (T) -> List<String>): T? {
        val target = liveUrl.trim()
        if (target.isEmpty() || items.isEmpty()) return null
        items.firstOrNull { item -> urlsOf(item).any { it == target } }?.let { return it }
        val targetKey = streamFileKey(target) ?: return null
        return items.firstOrNull { item -> urlsOf(item).any { streamFileKey(it) == targetKey } }
    }

    private fun streamFileKey(url: String): String? {
        val path = url.substringBefore('?').substringBefore('#')
        val name = path.substringAfterLast('/')
        return name.takeIf { it.isNotEmpty() && '.' in it }
    }

    private fun pickSelectedVideo(videos: List<VideoStreamInfo>, qn: Int, codecId: Int): VideoStreamInfo? {
        if (videos.isEmpty()) return null
        if (qn > 0 && codecId > 0) {
            videos.firstOrNull { it.quality == qn && it.codecId == codecId }?.let { return it }
        }
        if (qn > 0) {
            videos.firstOrNull { it.quality == qn }?.let { return it }
        }
        return videos.first()
    }

    private fun pickSelectedAudio(audios: List<AudioStreamInfo>, audioId: Int): AudioStreamInfo? {
        if (audios.isEmpty()) return null
        if (audioId > 0) {
            audios.firstOrNull { it.id == audioId }?.let { return it }
        }
        return audios.maxByOrNull { it.bandwidth } ?: audios.first()
    }

    /** Passively parses a `Viewunite/View` protobuf reply for aid/cid/bvid/cover/title/owner.mid; null if malformed. */
    fun parseViewReply(bytes: ByteArray): CapturedVideoMeta? {
        if (bytes.isEmpty()) return null
        return runCatching { decodeViewReply(ProtoMessage.parse(bytes)) }.getOrNull()
    }

    private fun decodeViewReply(reply: ProtoMessage): CapturedVideoMeta? {
        val arc = reply.message(Viewunite.ViewReply.ARC) ?: return null
        val aid = arc.varint(Viewunite.Arc.AID) ?: 0L
        val cid = arc.varint(Viewunite.Arc.CID) ?: 0L
        val bvid = arc.string(Viewunite.Arc.BVID).orEmpty().trim().ifEmpty {
            if (aid in Bvid.AIDS) Bvid.of(aid) else ""
        }
        if (bvid.isEmpty() && aid <= 0L) return null
        val cover = normalizeCoverUrl(arc.string(Viewunite.Arc.COVER).orEmpty())
        val title = arc.string(Viewunite.Arc.TITLE).orEmpty().trim()
        val owner = reply.message(Viewunite.ViewReply.OWNER)
        val upMid = owner?.varint(Viewunite.Owner.MID) ?: 0L
        val parts = decodeViewParts(reply)
        return CapturedVideoMeta(
            aid = aid,
            cid = cid,
            bvid = bvid,
            title = title,
            coverUrl = cover,
            upMid = upMid,
            parts = parts,
        )
    }

    private fun decodeViewParts(reply: ProtoMessage): List<VideoPartInfo> {
        val supplement = reply.message(Viewunite.ViewReply.SUPPLEMENT) ?: return emptyList()
        val typeUrl = supplement.string(Playerunite.AnyMessage.TYPE_URL).orEmpty()
        if (!typeUrl.endsWith("ViewUgcAny")) return emptyList()
        val ugc = supplement.message(Playerunite.AnyMessage.VALUE) ?: return emptyList()
        return ugc.messages(VIEW_UGC_ANY_PAGES).mapIndexedNotNull { index, page ->
            val cid = page.varint(PAGE_CID) ?: 0L
            if (cid <= 0L) null else VideoPartInfo(cid, index + 1, page.string(PAGE_PART).orEmpty().trim())
        }
    }

    /** Parses `/x/web-interface/view` JSON reply. */
    fun parseWebViewMeta(json: String): CapturedVideoMeta? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        if (root.optInt("code", -1) != 0) return null
        val data = root.optJSONObject("data") ?: return null
        val aid = data.optLong("aid", 0L)
        val cid = data.optLong("cid", 0L)
        val bvid = data.optString("bvid").trim().ifEmpty {
            if (aid in Bvid.AIDS) Bvid.of(aid) else ""
        }
        if (bvid.isEmpty() && aid <= 0L) return null
        val cover = normalizeCoverUrl(data.optString("pic"))
        val title = data.optString("title").trim()
        val owner = data.optJSONObject("owner")
        val upMid = owner?.optLong("mid", 0L) ?: 0L
        val parts = parseWebViewParts(data.optJSONArray("pages"))
        return CapturedVideoMeta(
            aid = aid,
            cid = cid,
            bvid = bvid,
            title = title,
            coverUrl = cover,
            upMid = upMid,
            parts = parts,
        )
    }

    private fun parseWebViewParts(array: JSONArray?): List<VideoPartInfo> {
        if (array == null || array.length() == 0) return emptyList()
        return buildList(array.length()) {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val cid = obj.optLong("cid", 0L)
                if (cid <= 0L) continue
                val page = obj.optInt("page", 0).takeIf { it > 0 } ?: (i + 1)
                add(VideoPartInfo(cid, page, obj.optString("part").trim()))
            }
        }
    }

    /** Parses `/x/player/wbi/playurl` or `/x/player/playurl` JSON into ordered DASH [DownloadOption]s. */
    fun parsePlayUrlOptions(json: String): Result<List<DownloadOption>> = runCatching {
        val root = JSONObject(json)
        val code = root.optInt("code", -1)
        if (code != 0) {
            val msg = root.optString("message").ifBlank { "获取播放流失败" }
            error("接口错误 ($code)：$msg")
        }
        val data = root.optJSONObject("data") ?: error("播放流返回为空")
        val dash = data.optJSONObject("dash") ?: error("当前视频无可用的 DASH 流")
        val durationSec = dash.optLong("duration", data.optLong("timelength", 0L) / 1000L)

        val qnDesc = HashMap<Int, String>()
        val acceptQ = data.optJSONArray("accept_quality")
        val acceptD = data.optJSONArray("accept_description")
        if (acceptQ != null && acceptD != null) {
            for (i in 0 until minOf(acceptQ.length(), acceptD.length())) {
                qnDesc[acceptQ.optInt(i)] = acceptD.optString(i)
            }
        }

        // Prefer standard AAC audio from `dash.audio` (highest bandwidth) for universal Android MediaMuxer MP4 compatibility.
        val audio = bestStandardAudio(dash.optJSONArray("audio"))
        val audioUrls = audio?.allUrls.orEmpty()
        val audioState = when {
            audio != null -> DownloadAudioState.COMPATIBLE
            hasAnyDashAudio(dash) -> DownloadAudioState.UNSUPPORTED_FORMAT
            else -> DownloadAudioState.NO_AUDIO
        }
        val audioLabel = when (audioState) {
            DownloadAudioState.COMPATIBLE -> audio!!.label
            DownloadAudioState.UNSUPPORTED_FORMAT -> "无兼容 AAC 音轨（仅视频）"
            DownloadAudioState.NO_AUDIO -> "无音轨"
        }
        val audioBandwidth = audio?.bandwidth ?: 0L

        val videos = dash.optJSONArray("video") ?: error("未找到可用视频流")
        val parsed = ArrayList<DownloadOption>(videos.length())
        for (i in 0 until videos.length()) {
            val v = videos.optJSONObject(i) ?: continue
            val qn = v.optInt("id", 0)
            val urls = extractJsonUrls(v)
            if (urls.isEmpty()) continue
            val codecId = v.optInt("codecid", 0)
            val width = v.optInt("width", 0)
            val height = v.optInt("height", 0)
            val bandwidth = v.optLong("bandwidth", 0L)
            val frameRate = v.optString("frameRate").ifBlank { v.optString("frame_rate") }
            val sizeBytes = estimateSizeBytes(v.optLong("size", 0L), bandwidth + audioBandwidth, durationSec)
            val desc = qnDesc[qn]?.takeIf { it.isNotBlank() } ?: qualityLabel(qn)
            parsed.add(
                DownloadOption(
                    qn = qn,
                    description = desc,
                    codecId = codecId,
                    width = width,
                    height = height,
                    bandwidth = bandwidth,
                    frameRate = frameRate,
                    sizeBytes = sizeBytes,
                    videoUrls = urls,
                    audioUrls = audioUrls,
                    audioLabel = audioLabel,
                    audioBandwidth = audioBandwidth,
                    audioState = audioState,
                ),
            )
        }
        val ordered = sortAndDeduplicateOptions(parsed)
        if (ordered.isEmpty()) error("未解析到有效画质")
        ordered
    }

    /**
     * Builds download options from passively captured gRPC streams as a fallback. Drops URLs whose `deadline` is past
     * [nowSec], and never picks FLAC / Dolby audio: Android MediaMuxer cannot put them in MP4, so with no AAC track
     * the option is video-only rather than failing after the whole video downloads.
     */
    fun optionsFromCaptured(play: CapturedPlayInfo, nowSec: Long = System.currentTimeMillis() / 1000L): List<DownloadOption> {
        val durationSec = play.durationMs / 1000L
        val audio = play.audios
            .filter { isAacAudio(it.id, it.codecId) }
            .mapNotNull { a -> liveUrls(a.allUrls, nowSec).takeIf { it.isNotEmpty() }?.let { a to it } }
            .maxByOrNull { (a, _) -> a.bandwidth }
        val audioUrls = audio?.second.orEmpty()
        val hasUnsupportedAudio = play.audios.any { !isAacAudio(it.id, it.codecId) && liveUrls(it.allUrls, nowSec).isNotEmpty() }
        val audioState = when {
            audio != null -> DownloadAudioState.COMPATIBLE
            hasUnsupportedAudio -> DownloadAudioState.UNSUPPORTED_FORMAT
            else -> DownloadAudioState.NO_AUDIO
        }
        val audioLabel = when (audioState) {
            DownloadAudioState.COMPATIBLE -> audio!!.first.label
            DownloadAudioState.UNSUPPORTED_FORMAT -> "无兼容 AAC 音轨（仅视频）"
            DownloadAudioState.NO_AUDIO -> "无音轨"
        }
        val audioBandwidth = audio?.first?.bandwidth ?: 0L
        val audioSize = audio?.first?.sizeBytes ?: 0L

        val options = play.videos.mapNotNull { v ->
            val urls = liveUrls(v.allUrls, nowSec)
            if (urls.isEmpty()) return@mapNotNull null
            val rawSize = if (v.sizeBytes > 0L) v.sizeBytes + audioSize else 0L
            DownloadOption(
                qn = v.quality,
                description = v.description.ifBlank { qualityLabel(v.quality) },
                codecId = v.codecId,
                width = v.width,
                height = v.height,
                bandwidth = v.bandwidth,
                frameRate = v.frameRate,
                sizeBytes = estimateSizeBytes(rawSize, v.bandwidth + audioBandwidth, durationSec),
                videoUrls = urls,
                audioUrls = audioUrls,
                audioLabel = audioLabel,
                audioBandwidth = audioBandwidth,
                audioState = audioState,
            )
        }
        return sortAndDeduplicateOptions(options)
    }

    private fun hasAnyDashAudio(dash: JSONObject): Boolean {
        fun arrayHasStream(array: JSONArray?): Boolean {
            if (array == null) return false
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                if (extractJsonUrls(obj).isNotEmpty()) return true
            }
            return false
        }
        if (arrayHasStream(dash.optJSONArray("audio"))) return true
        if (arrayHasStream(dash.optJSONObject("dolby")?.optJSONArray("audio"))) return true
        val flacAudio = dash.optJSONObject("flac")?.optJSONObject("audio")
        return flacAudio != null && extractJsonUrls(flacAudio).isNotEmpty()
    }

    private fun isAacAudio(id: Int, codecId: Int): Boolean =
        id != AUDIO_ID_DOLBY && id != AUDIO_ID_FLAC && codecId !in NON_AAC_AUDIO_CODECS

    private fun liveUrls(urls: List<String>, nowSec: Long): List<String> = urls.filter { url ->
        val deadline = DEADLINE_REGEX.find(url)?.groupValues?.get(1)?.toLongOrNull()
        deadline == null || deadline > nowSec + DEADLINE_MARGIN_SEC
    }

    private fun bestStandardAudio(array: JSONArray?): AudioStreamInfo? {
        if (array == null || array.length() == 0) return null
        val items = ArrayList<AudioStreamInfo>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val urls = extractJsonUrls(obj)
            if (urls.isEmpty()) continue
            val id = obj.optInt("id", 0)
            val codecId = obj.optInt("codecid", 0)
            if (!isAacAudio(id, codecId)) continue
            items.add(
                AudioStreamInfo(
                    id = id,
                    bandwidth = obj.optLong("bandwidth", 0L),
                    codecId = codecId,
                    sizeBytes = obj.optLong("size", 0L),
                    baseUrl = urls.first(),
                    backupUrls = urls.drop(1),
                ),
            )
        }
        return items.maxByOrNull { it.bandwidth }
    }

    private fun extractJsonUrls(obj: JSONObject): List<String> = buildList {
        val base = obj.optString("baseUrl").ifBlank { obj.optString("base_url") }.trim()
        if (base.isNotEmpty()) add(base)
        val backups = obj.optJSONArray("backupUrl") ?: obj.optJSONArray("backup_url")
        if (backups != null) {
            for (i in 0 until backups.length()) {
                val u = backups.optString(i).trim()
                if (u.isNotEmpty() && u !in this) add(u)
            }
        }
    }

    private fun sortAndDeduplicateOptions(options: List<DownloadOption>): List<DownloadOption> =
        options
            .groupBy { it.qn to it.codecId }
            .values
            .map { group -> group.maxBy { it.bandwidth } }
            .sortedWith(
                compareBy<DownloadOption>(
                    { -qualityRank(it.qn) },
                    { codecRank(it.codecId) },
                    { -it.bandwidth },
                ),
            )

    /** Ranks known quality tiers (8K > Dolby Vision > HDR Vivid > HDR > 4K > ...) while keeping unknown higher qns above. */
    private fun qualityRank(qn: Int): Int = when (qn) {
        127 -> 255
        126 -> 253
        129 -> 252
        125 -> 251
        else -> qn * 2
    }

    /** Prefer HEVC/AVC before AV1 for broadest Android MediaMuxer & player compatibility. */
    private fun codecRank(codecId: Int): Int = when (codecId) {
        12 -> 0
        7 -> 1
        13 -> 2
        else -> 3
    }

    private fun estimateSizeBytes(reported: Long, totalBps: Long, durationSec: Long): Long = when {
        reported > 0L -> reported
        totalBps > 0L && durationSec > 0L -> (totalBps / 8L) * durationSec
        else -> 0L
    }

    /** Parses `/x/web-interface/view/conclusion/get` JSON reply. */
    fun parseAiSummary(json: String): AiSummaryOutcome {
        val root = runCatching { JSONObject(json) }.getOrNull()
            ?: return AiSummaryOutcome.Error("AI 总结响应格式无效")
        val apiCode = root.optInt("code", Int.MIN_VALUE)
        if (apiCode != 0) {
            val msg = root.optString("message").ifBlank { "请求失败" }
            return AiSummaryOutcome.Error("接口返回错误 ($apiCode)：$msg")
        }
        val data = root.optJSONObject("data")
            ?: return AiSummaryOutcome.Unavailable("接口未返回总结数据")
        val dataCode = data.optInt("code", 0)
        if (dataCode != 0) {
            val reason = when (dataCode) {
                1 -> "该视频暂不支持或尚未生成 AI 总结（可能缺少语音或字幕）"
                -1 -> "该视频不支持 AI 总结"
                else -> "暂无 AI 总结 (code=$dataCode)"
            }
            return AiSummaryOutcome.Unavailable(reason)
        }
        val modelResult = data.optJSONObject("model_result")
            ?: return AiSummaryOutcome.Unavailable("该视频暂无 AI 总结内容")
        val summary = modelResult.optString("summary").trim()
        val outlineArr = modelResult.optJSONArray("outline")
        val sections = buildList {
            if (outlineArr != null) {
                for (i in 0 until outlineArr.length()) {
                    val sec = outlineArr.optJSONObject(i) ?: continue
                    val title = sec.optString("title").trim()
                    val ts = sec.optLong("timestamp", 0L)
                    val partsArr = sec.optJSONArray("part_outline")
                    val parts = buildList {
                        if (partsArr != null) {
                            for (j in 0 until partsArr.length()) {
                                val p = partsArr.optJSONObject(j) ?: continue
                                val text = p.optString("content").trim()
                                if (text.isNotEmpty()) {
                                    add(AiSummaryPart(p.optLong("timestamp", 0L), text))
                                }
                            }
                        }
                    }
                    if (title.isNotEmpty() || parts.isNotEmpty()) {
                        add(AiSummarySection(title, ts, parts))
                    }
                }
            }
        }
        return if (summary.isEmpty() && sections.isEmpty()) {
            AiSummaryOutcome.Unavailable("该视频暂无可用的 AI 总结内容")
        } else {
            AiSummaryOutcome.Success(AiSummaryResult(summary, sections))
        }
    }

    fun formatAiSummaryText(result: AiSummaryResult): String = buildString {
        if (result.summary.isNotEmpty()) {
            appendLine("【内容摘要】")
            appendLine(result.summary)
        }
        if (result.sections.isNotEmpty()) {
            if (isNotEmpty()) appendLine()
            appendLine("【分段大纲】")
            for (sec in result.sections) {
                if (sec.title.isNotEmpty()) {
                    appendLine("[${formatTimestamp(sec.timestampSec)}] ${sec.title}")
                }
                for (part in sec.parts) {
                    appendLine("  · [${formatTimestamp(part.timestampSec)}] ${part.content}")
                }
            }
        }
    }.trim()

    fun formatTimestamp(seconds: Long): String {
        val safe = seconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    /** Upgrades scheme to https and strips CDN resize suffix after `@`. */
    fun normalizeCoverUrl(raw: String): String {
        val bare = raw.trim().substringBefore('@')
        if (bare.isEmpty()) return ""
        return when {
            bare.startsWith("//") -> "https:$bare"
            bare.startsWith("http://") -> "https://" + bare.removePrefix("http://")
            else -> bare
        }
    }

    fun coverExtension(url: String): String =
        url.substringBefore('?').substringAfterLast('.', "").lowercase(Locale.US)
            .takeIf { it in MIME_BY_EXTENSION } ?: "jpg"

    fun coverMime(extension: String): String = MIME_BY_EXTENSION[extension.lowercase(Locale.US)] ?: "image/jpeg"

    fun qualityLabel(qn: Int): String = QUALITY_NAMES[qn] ?: if (qn > 0) "QN $qn" else "未知"

    fun videoCodecLabel(codecId: Int): String = when (codecId) {
        7 -> "AVC / H.264"
        12 -> "HEVC / H.265"
        13 -> "AV1"
        0 -> "未知"
        else -> "ID $codecId"
    }

    fun videoCodecShort(codecId: Int): String = when (codecId) {
        7 -> "AVC"
        12 -> "HEVC"
        13 -> "AV1"
        else -> "Codec $codecId"
    }

    fun audioTierLabel(audioId: Int): String = when (audioId) {
        30216 -> "64K AAC"
        30232 -> "132K AAC"
        30280 -> "192K AAC"
        30250 -> "杜比全景声"
        30251 -> "Hi-Res 无损"
        0 -> "默认音轨"
        else -> "ID $audioId"
    }

    fun audioCodecLabel(codecId: Int, audioId: Int): String = when {
        audioId == 30251 -> "FLAC / Hi-Res"
        audioId == 30250 -> "E-AC-3 / 杜比全景声"
        codecId == 0 || codecId == 1 -> "AAC"
        codecId == 2 -> "MP3"
        codecId == 3 -> "FLAC"
        codecId == 4 -> "Opus"
        codecId == 5 -> "AC-3"
        codecId == 6 -> "E-AC-3"
        else -> "ID $codecId"
    }

    fun formatBitrate(bps: Long): String = when {
        bps <= 0L -> "未提供"
        bps >= 1_000_000L -> String.format(Locale.US, "%.2f Mbps (%d kbps)", bps / 1_000_000.0, bps / 1000L)
        else -> "${bps / 1000L} kbps"
    }

    fun formatBytes(bytes: Long): String = when {
        bytes <= 0L -> ""
        bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> "${bytes / 1024L} KB"
        else -> "$bytes B"
    }

    /** Formats the audio/destination hint shown in the download picker before starting a download. */
    fun formatDownloadAudioHint(option: DownloadOption, destination: String): String = when (option.audioState) {
        DownloadAudioState.COMPATIBLE ->
            "混流音轨：${option.audioLabel}（${formatBitrate(option.audioBandwidth)}） · 输出至 $destination"
        DownloadAudioState.NO_AUDIO ->
            "该视频无独立音轨，导出的 MP4 将无声音 · 输出至 $destination"
        DownloadAudioState.UNSUPPORTED_FORMAT ->
            "音轨格式无法封装进 MP4，导出的 MP4 将无声音 · 输出至 $destination"
    }

    /** Why Android's `MediaMuxer` on [sdkInt] cannot write [option] into an MP4, null when it can. See `MediaMuxer.addTrack`. */
    fun mp4MuxUnsupportedReason(option: DownloadOption, sdkInt: Int): String? =
        if (option.codecId == 13 && sdkInt < AV1_MIN_MUXER_SDK) "当前系统不支持 AV1 封装 MP4（需 Android 14+）" else null

    /** A warning, not a refusal: below Android 13 a Dolby Vision stream still exports when the system reads it as plain HEVC. */
    fun mp4MuxWarning(option: DownloadOption, sdkInt: Int): String? =
        if (option.qn == 126 && sdkInt < DOLBY_VISION_MIN_MUXER_SDK) "Android 13 以下可能无法导出杜比视界" else null

    /** Formats a multi-P part label for display in dialogs, or empty for single-part videos. */
    fun formatPartLabel(partNumber: Int, partTitle: String): String {
        if (partNumber <= 0) return ""
        val clean = partTitle.trim()
        return if (clean.isNotEmpty()) "P$partNumber · $clean" else "P$partNumber"
    }

    /**
     * Produces a safe MP4 filename. Single-part videos keep the original `title_bvid_tier_codec.mp4` shape;
     * multi-part videos (`partNumber > 0`) include `P<n>` and the sanitized part title within filesystem limits.
     */
    fun buildExportFileName(
        title: String,
        bvid: String,
        qn: Int,
        codecId: Int,
        partNumber: Int = 0,
        partTitle: String = "",
    ): String {
        val tier = when (qn) {
            127 -> "8K"
            126 -> "Dolby"
            125 -> "HDR"
            120 -> "4K"
            116 -> "1080P60"
            112 -> "1080P+"
            80 -> "1080P"
            74 -> "720P60"
            64 -> "720P"
            32 -> "480P"
            16 -> "360P"
            else -> "QN$qn"
        }
        val codec = videoCodecShort(codecId).replace(" ", "")
        if (partNumber <= 0) {
            val cleanTitle = sanitizeFileName(title, maxLen = 40)
            return if (cleanTitle.isNotEmpty()) "${cleanTitle}_${bvid}_${tier}_$codec.mp4" else "${bvid}_${tier}_$codec.mp4"
        }
        val cleanTitle = sanitizeFileName(title, maxLen = 30, maxBytes = 90)
        val cleanPart = sanitizeFileName(partTitle, maxLen = 20, maxBytes = 60)
        val partSegment = if (cleanPart.isNotEmpty() && !cleanPart.equals(cleanTitle, ignoreCase = true)) {
            "P${partNumber}_$cleanPart"
        } else {
            "P$partNumber"
        }
        val prefix = if (cleanTitle.isNotEmpty()) "${cleanTitle}_$partSegment" else partSegment
        return "${prefix}_${bvid}_${tier}_$codec.mp4"
    }

    fun sanitizeFileName(raw: String, maxLen: Int = 40, maxBytes: Int = 120): String {
        val cleaned = raw.trim()
            .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
            .replace(Regex("""\s+"""), " ")
            .trim('.', ' ', '_')
        if (cleaned.isEmpty()) return ""
        val out = StringBuilder(cleaned.length.coerceAtMost(maxLen))
        var bytes = 0
        var i = 0
        while (i < cleaned.length) {
            val cp = cleaned.codePointAt(i)
            val charCount = Character.charCount(cp)
            val utf8Bytes = when {
                cp <= 0x7F -> 1
                cp <= 0x7FF -> 2
                cp <= 0xFFFF -> 3
                else -> 4
            }
            if (out.length + charCount > maxLen || bytes + utf8Bytes > maxBytes) break
            out.appendCodePoint(cp)
            bytes += utf8Bytes
            i += charCount
        }
        return out.toString().trimEnd('.', ' ', '_')
    }

    fun extractBvidFromText(text: String?): String? =
        text?.takeIf { it.isNotBlank() }?.let { BVID_REGEX.find(it)?.value }

    fun extractAidFromUri(uri: String?): Long? =
        uri?.takeIf { it.isNotBlank() }?.let { AID_URI_REGEX.find(it)?.groupValues?.getOrNull(1)?.toLongOrNull() }
}
