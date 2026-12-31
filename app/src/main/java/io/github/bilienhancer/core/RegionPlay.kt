package io.github.bilienhancer.core

import io.github.bilienhancer.core.Playerunite.AnyMessage
import io.github.bilienhancer.core.Playerunite.ArcConfsEntry
import io.github.bilienhancer.core.Playerunite.BackgroundInfo
import io.github.bilienhancer.core.Playerunite.BizType
import io.github.bilienhancer.core.Playerunite.ConfType
import io.github.bilienhancer.core.Playerunite.DashItem
import io.github.bilienhancer.core.Playerunite.DashVideo
import io.github.bilienhancer.core.Playerunite.Dialog
import io.github.bilienhancer.core.Playerunite.DialogMapEntry
import io.github.bilienhancer.core.Playerunite.Dimension
import io.github.bilienhancer.core.Playerunite.ExtraContentEntry
import io.github.bilienhancer.core.Playerunite.GuideStyle
import io.github.bilienhancer.core.Playerunite.PgcAny
import io.github.bilienhancer.core.Playerunite.PgcBusiness
import io.github.bilienhancer.core.Playerunite.PgcDialog
import io.github.bilienhancer.core.Playerunite.PgcEndPage
import io.github.bilienhancer.core.Playerunite.PgcEpisode
import io.github.bilienhancer.core.Playerunite.PgcSeason
import io.github.bilienhancer.core.Playerunite.PgcViewInfo
import io.github.bilienhancer.core.Playerunite.PlayArc
import io.github.bilienhancer.core.Playerunite.PlayArcConf
import io.github.bilienhancer.core.Playerunite.PlayViewUniteReply
import io.github.bilienhancer.core.Playerunite.PlayViewUniteReq
import io.github.bilienhancer.core.Playerunite.Stream
import io.github.bilienhancer.core.Playerunite.StreamInfo
import io.github.bilienhancer.core.Playerunite.TextInfo
import io.github.bilienhancer.core.Playerunite.VideoVod
import io.github.bilienhancer.core.Playerunite.ViewInfo
import io.github.bilienhancer.core.Playerunite.VodInfo
import org.json.JSONArray
import org.json.JSONObject

private val STREAM_INFO_FIELDS = listOf(
    JsonField(StreamInfo.QUALITY, "quality", JsonKind.Varint),
    JsonField(StreamInfo.FORMAT, "format"),
    JsonField(StreamInfo.DESCRIPTION, "description"),
    JsonField(StreamInfo.NEED_VIP, "need_vip", JsonKind.Varint),
    JsonField(StreamInfo.NEED_LOGIN, "need_login", JsonKind.Varint),
    JsonField(StreamInfo.NO_REXCODE, "no_rexcode", JsonKind.Varint),
    JsonField(StreamInfo.ATTRIBUTE, "attribute", JsonKind.Varint),
    JsonField(StreamInfo.NEW_DESCRIPTION, "new_description"),
    JsonField(StreamInfo.DISPLAY_DESC, "display_desc"),
    JsonField(StreamInfo.SUPERSCRIPT, "superscript"),
)

private val DASH_VIDEO_FIELDS = listOf(
    JsonField(DashVideo.BASE_URL, "base_url"),
    JsonField(DashVideo.BACKUP_URL, "backup_url"),
    JsonField(DashVideo.BANDWIDTH, "bandwidth", JsonKind.Varint),
    JsonField(DashVideo.CODECID, "codecid", JsonKind.Varint),
    JsonField(DashVideo.MD5, "md5"),
    JsonField(DashVideo.SIZE, "size", JsonKind.Varint),
    JsonField(DashVideo.NO_REXCODE, "no_rexcode", JsonKind.Varint),
    JsonField(DashVideo.FRAME_RATE, "frame_rate"),
    JsonField(DashVideo.WIDTH, "width", JsonKind.Varint),
    JsonField(DashVideo.HEIGHT, "height", JsonKind.Varint),
)

private val DASH_ITEM_FIELDS = listOf(
    JsonField(DashItem.ID, "id", JsonKind.Varint),
    JsonField(DashItem.BASE_URL, "base_url"),
    JsonField(DashItem.BACKUP_URL, "backup_url"),
    JsonField(DashItem.BANDWIDTH, "bandwidth", JsonKind.Varint),
    JsonField(DashItem.CODECID, "codecid", JsonKind.Varint),
    JsonField(DashItem.MD5, "md5"),
    JsonField(DashItem.SIZE, "size", JsonKind.Varint),
    JsonField(DashItem.FRAME_RATE, "frame_rate"),
)

private val DIMENSION_FIELDS = listOf(
    JsonField(Dimension.WIDTH, "width", JsonKind.Varint),
    JsonField(Dimension.HEIGHT, "height", JsonKind.Varint),
    JsonField(Dimension.ROTATE, "rotate", JsonKind.Varint),
)

/** What the player offers for an episode it only knows from a parse server. Nothing that acts on Bilibili's own video by its id. */
private val REBUILT_CONTROLS = longArrayOf(
    ConfType.FLIPCONF, ConfType.SUBTITLE, ConfType.PLAYBACKRATE, ConfType.TIMEUP, ConfType.PLAYBACKMODE, ConfType.SCALEMODE,
    ConfType.BACKGROUNDPLAY, ConfType.SCREENSHOT, ConfType.LOCKSCREEN, ConfType.PLAYBACKSPEED, ConfType.DEFINITION, ConfType.SELECTIONS,
    ConfType.NEXT, ConfType.SMALLWINDOW, ConfType.OUTERDM, ConfType.INNERDM, ConfType.RECORDSCREEN,
)

private val HTTP_URL = Regex("^https?://", RegexOption.IGNORE_CASE)

private val RESTRICTION_NOTE = Regex("[僅仅]限")

/** The regions that may play a season titled [title]: those its 僅限 note names, or all of them. */
private fun regionsFor(title: String): List<Region> {
    val note = RESTRICTION_NOTE.find(title) ?: return Region.entries
    val named = title.substring(note.range.last + 1)
    return Region.entries.filter { it.named.containsMatchIn(named) }.ifEmpty { Region.entries }
}

/** Plays an episode Bilibili refuses from a parse server: fills its reply when it sent one without streams, else builds one. */
internal object RegionPlay {
    private const val TIMEOUT_MS = 12_000L
    private const val FAILED = "番剧地区解锁失败"
    private const val CREDENTIAL_HINT = "服务器可能需要账号密钥，可在设置中开启"
    private const val AREA_LIMIT = "area_limit"
    private const val START_PLAYING = "start_playing"
    private const val PGC_TYPE_URL = "type.googleapis.com/bilibili.app.playerunite.pgcanymodel.PGCAnyModel"

    /** `Stream.segment_video`, which is MP4 rather than DASH. */
    private const val SEGMENT_VIDEO = 3

    /** What the player, or a [download], asked for. [codec] is a `codecid`. */
    private class Wanted(val qn: Int, val codec: Long?, val download: Boolean)

    /** A reply with video to play. [formats] has each quality once, and [videos] maps those with a URL to their entries. */
    private class Playable(
        val body: JSONObject,
        val formats: List<JSONObject>,
        val videos: Map<Int, List<JSONObject>>,
        val audios: List<JSONObject>,
        val dimension: JSONObject? = null,
    )

    /** A play API: [own] is what it takes beside the common parameters, and [read] finds the video in its reply, or null. */
    private enum class Api(val path: String, val own: (EpisodeIds) -> Map<String, String>, val read: (JSONObject) -> Playable?) {
        BILIBILI(
            "/pgc/player/api/playurl",
            { mapOf("cid" to it.cid.toString(), "otype" to "json", "module" to "pgc") },
            { body ->
                body.optJSONObject("dash")?.let { dash ->
                    playable(
                        body,
                        body.optJSONArray("support_formats").objects(),
                        dash.optJSONArray("video").objects().groupBy { it.optInt("id") },
                        dash.optJSONArray("audio"),
                    )
                }
            },
        ),
        INTERNATIONAL(
            "/intl/gateway/v2/ogv/playurl",
            { mapOf("s_locale" to "zh_SG") },
            { body ->
                val data = body.optJSONObject("data")
                data?.optJSONObject("video_info")?.let { info ->
                    // Its members-only qualities are those of another service, whose membership Bilibili does not sell.
                    val streams = info.optJSONArray("stream_list").objects().onEach { stream ->
                        stream.optJSONObject("stream_info")?.run { remove("need_vip"); remove("need_login") }
                    }
                        .mapNotNull { stream -> stream.optJSONObject("stream_info")?.let { it to stream.optJSONObject("dash_video") } }
                    playable(
                        info,
                        streams.map { it.first },
                        streams.groupBy({ it.first.optInt("quality") }, { it.second }).mapValues { it.value.filterNotNull() },
                        info.optJSONArray("dash_audio"),
                        data.optJSONObject("dimension"),
                    )
                }
            },
        ),
    }

    private val Region.api get() = if (this == Region.TH) Api.INTERNATIONAL else Api.BILIBILI

    /** What the asked regions said, and the first of them with video. */
    private class Answers(val replies: Map<Region, RegionReply>, val found: Pair<Region, Playable>? = null)

    /** For the player. */
    fun prepare(request: ByteArray): Exchange? = prepare(request, download = false)

    /** For the 缓存 sheet, which asks for the qualities of an episode, and for the download itself. */
    fun prepareDownload(request: ByteArray): Exchange? = prepare(request, download = true)

    private fun prepare(request: ByteArray, download: Boolean): Exchange? {
        val servers = RegionUnlock.configured()
        val client = RegionUnlock.servers
        if (servers.isEmpty() || client == null) return null
        val message = ProtoMessage.parse(request)
        val vod = message.message(PlayViewUniteReq.VOD) ?: return null
        if ((vod.varint(VideoVod.DOWNLOAD) ?: 0) > 0 != download) return null
        val codec = when (vod.varint(VideoVod.PREFER_CODEC_TYPE)) {
            1L -> 7L
            2L -> 12L
            3L -> 13L
            else -> null
        }
        val wanted = Wanted(vod.varint(VideoVod.QN)?.toInt() ?: 0, codec, download)
        val aid = vod.varint(VideoVod.AID) ?: 0
        val cid = vod.varint(VideoVod.CID) ?: 0
        // What [recover] builds comes to [edit] too, and is not Bilibili's.
        var rebuilt = false
        val edit = { bytes: ByteArray ->
            val reply = ProtoMessage.parse(bytes)
            if (unlock(reply, cid, wanted, servers, client)) {
                reply.toByteArray()
            } else {
                if (!rebuilt && !download && plays(reply)) {
                    RegionUnlock.playedByBilibili(cid)
                    reply.message(PlayViewUniteReply.PLAY_ARC)?.varint(PlayArc.CID)?.let(RegionUnlock::playedByBilibili)
                }
                bytes
            }
        }

        // Only Southeast Asia has episodes Bilibili knows nothing of. The others get a reply, without streams, unless it is for a download.
        val able = if (download) servers else servers.filterKeys { it == Region.TH }
        // The 缓存 sheet asks for the qualities of an episode by its video alone.
        val listed = if (download) RegionUnlock.listed(cid)?.takeIf { aid == 0L || it.aid == aid } else null
        val seasonId = message.extraId("season_id").takeIf { it > 0 } ?: listed?.seasonId ?: 0
        val episodeId = message.extraId("ep_id").takeIf { it > 0 } ?: listed?.id ?: StandInId.episodeOf(cid) ?: 0
        if (able.isEmpty() || episodeId == 0L && seasonId == 0L) return Exchange(request, edit)
        if (StandInId.isOne(cid)) {
            vod.remove(VideoVod.AID)
            vod.remove(VideoVod.CID)
        }
        fun recover(code: Int): ByteArray? {
            if (code !in if (download) DOWNLOAD_REFUSALS else REGION_REFUSALS) return null
            val episode = if (episodeId > 0) EpisodeIds.of(episodeId, seasonId, aid, cid)
            else RegionSeason.ask(seasonId, episodeId = 0)?.episodeOf(aid, cid) ?: return null
            rebuilt = true
            return rebuild(episode, wanted, able, client)
        }
        return Exchange(message.toByteArray(), edit) { code, _ -> recover(code) }
    }

    /** Whether [reply] has video. A quality it only lists has nothing but its description. */
    fun plays(reply: ProtoMessage): Boolean = reply.message(PlayViewUniteReply.VOD_INFO)?.messages(VodInfo.STREAM_LIST).orEmpty()
        .any { it.has(Stream.DASH_VIDEO) || it.has(SEGMENT_VIDEO) || it.has(Stream.MULTI_DASH_VIDEO) }

    private fun ProtoMessage.extraId(key: String): Long = messages(PlayViewUniteReq.EXTRA_CONTENT)
        .lastOrNull { it.string(ExtraContentEntry.KEY) == key }?.string(ExtraContentEntry.VALUE)?.toLongOrNull() ?: 0

    private fun ask(episode: EpisodeIds, wanted: Wanted, servers: Map<Region, String>, client: RegionServers): Answers {
        if (servers.isEmpty()) return Answers(emptyMap()).also { note(EventCode.REGION_NO_SERVER) }
        note(EventCode.REGION_ASKED)
        val common = mapOf(
            "ep_id" to episode.id.toString(),
            "qn" to wanted.qn.toString(),
            "fnver" to "0",
            "fnval" to "4048",
            "fourk" to "1",
        )
        val calls = servers.map { (region, server) ->
            RegionCall(region, server, region.api.path, common + region.api.own(episode) + RegionUnlock.clientParams(region))
        }
        val first = RegionUnlock.firstFor(episode.id, episode.seasonId, servers.keys)
        val replies = client.ask(calls, TIMEOUT_MS, first) { region, reply -> region.api.playable(reply) != null }
        val found = replies.firstNotNullOfOrNull { (region, reply) -> region.api.playable(reply)?.let { region to it } }
        note(if (found == null) EventCode.REGION_NOT_FOUND else EventCode.REGION_FOUND)
        return Answers(replies, found)
    }

    private fun note(code: EventCode) = Trail.note(Features.REGION_UNLOCK, code)

    /** Edits [reply] when it refuses an episode for its region. False, with nothing changed, when it does not. */
    private fun unlock(reply: ProtoMessage, requestCid: Long, wanted: Wanted, servers: Map<Region, String>, client: RegionServers): Boolean {
        val supplement = reply.message(PlayViewUniteReply.SUPPLEMENT) ?: return false
        if (supplement.string(AnyMessage.TYPE_URL)?.endsWith("PGCAnyModel") != true) return false
        val pgc = supplement.message(AnyMessage.VALUE) ?: return false
        val viewInfo = pgc.message(PgcAny.VIEW_INFO) ?: return false
        val dialogs = listOfNotNull(
            viewInfo.message(PgcViewInfo.DIALOG),
            viewInfo.message(PgcViewInfo.END_PAGE)?.message(PgcEndPage.DIALOG),
        ).filter { it.string(PgcDialog.TYPE) == AREA_LIMIT }
        if (dialogs.isEmpty()) return false
        val business = pgc.message(PgcAny.BUSINESS) ?: return false
        val info = business.message(PgcBusiness.EPISODE_INFO) ?: return false
        val episodeId = info.varint(PgcEpisode.EP_ID) ?: return false
        val cid = listOfNotNull(info.varint(PgcEpisode.CID), requestCid).firstOrNull { it > 0 } ?: StandInId.of(episodeId)
        val season = info.message(PgcEpisode.SEASON_INFO)
        val episode = EpisodeIds(episodeId, season?.varint(PgcSeason.SEASON_ID) ?: 0, info.varint(PgcEpisode.AID) ?: 0, cid)

        val regions = regionsFor(season?.string(PgcSeason.TITLE).orEmpty())
        val asked = servers.filterKeys { it in regions }
        val answers = ask(episode, wanted, asked, client)
        val playerInfo = reply.message(PlayViewUniteReply.VIEW_INFO)
        if (answers.found == null) {
            val text = failure(regions, asked.keys, answers.replies)
            for (dialog in dialogs) {
                dialog.setString(PgcDialog.MSG, text)
                dialog.say(PgcDialog.TITLE, PgcDialog.SUBTITLE, text)
            }
            playerInfo?.messages(ViewInfo.DIALOG_MAP)
                ?.filter { it.string(DialogMapEntry.KEY) == START_PLAYING }
                ?.forEach { it.message(DialogMapEntry.VALUE)?.say(Dialog.TITLE, Dialog.SUBTITLE, text) }
            return true
        }
        viewInfo.remove(PgcViewInfo.DIALOG)
        viewInfo.remove(PgcViewInfo.END_PAGE)
        viewInfo.remove(PgcViewInfo.EXT_DIALOG)
        playerInfo?.removeIf(ViewInfo.DIALOG_MAP) { it.string(DialogMapEntry.KEY) == START_PLAYING }
        val (region, video) = answers.found
        play(reply, episode, region, video, wanted)
        return true
    }

    /**
     * The whole reply for an episode Bilibili refused to answer for. The player picks its page by `video_type`, takes the
     * ids of its next request from `episode_info`, and has the controls `play_arc_conf` lists. Without video it says why, which
     * only the player shows. For a download that is null: the 缓存 sheet crashes on a reply without qualities, not on a refusal.
     */
    private fun rebuild(episode: EpisodeIds, wanted: Wanted, servers: Map<Region, String>, client: RegionServers): ByteArray? {
        val answers = ask(episode, wanted, servers, client)
        if (answers.found == null && wanted.download) return null
        val video = answers.found?.second
        val duration = video?.body?.optLong("timelength") ?: 0
        val dimension = video?.dimension?.let { jsonMessage(it, DIMENSION_FIELDS) }
        val bytes = ProtoMessage.build { reply ->
            reply.addMessage(PlayViewUniteReply.VOD_INFO, ByteArray(0))
            reply.addMessage(PlayViewUniteReply.PLAY_ARC_CONF, controls(episode))
            reply.addMessage(PlayViewUniteReply.SUPPLEMENT, ProtoMessage.build { any ->
                any.setString(AnyMessage.TYPE_URL, PGC_TYPE_URL)
                any.addMessage(AnyMessage.VALUE, ProtoMessage.build { it.addMessage(PgcAny.BUSINESS, business(episode, duration)) })
            })
            reply.addMessage(PlayViewUniteReply.PLAY_ARC, ProtoMessage.build { arc ->
                arc.setVarint(PlayArc.VIDEO_TYPE, BizType.PGC)
                arc.setVarint(PlayArc.AID, episode.aid)
                arc.setVarint(PlayArc.CID, episode.cid)
                if (dimension != null) arc.addMessage(PlayArc.DIMENSION, dimension)
                arc.setVarint(PlayArc.DURATION, (duration + 999) / 1000)
                arc.setVarint(PlayArc.WATCH_TIME_LENGTH, duration)
                arc.setVarint(PlayArc.DURATION_MS, duration)
            })
            if (video == null) {
                val text = failure(servers.keys, servers.keys, answers.replies)
                reply.addMessage(PlayViewUniteReply.VIEW_INFO, ProtoMessage.build { it.addMessage(ViewInfo.DIALOG_MAP, startDialog(text)) })
            }
        }
        val (region, found) = answers.found ?: return bytes
        return ProtoMessage.edit(bytes) { play(it, episode, region, found, wanted) }
    }

    private fun business(episode: EpisodeIds, duration: Long) = ProtoMessage.build { business ->
        business.setVarint(PgcBusiness.EP_WHOLE_DURATION, duration)
        business.addMessage(PgcBusiness.EPISODE_INFO, ProtoMessage.build { info ->
            info.setVarint(PgcEpisode.EP_ID, episode.id)
            info.setVarint(PgcEpisode.CID, episode.cid)
            info.setVarint(PgcEpisode.AID, episode.aid)
            info.setVarint(PgcEpisode.EP_STATUS, 2)
            info.addMessage(PgcEpisode.SEASON_INFO, ProtoMessage.build {
                it.setVarint(PgcSeason.SEASON_ID, episode.seasonId)
                it.setVarint(PgcSeason.SEASON_TYPE, 1)
            })
        })
    }

    /** Sending danmaku is the one control that is on unless listed as off. An episode under a [StandInId] has none. */
    private fun controls(episode: EpisodeIds) = ProtoMessage.build { conf ->
        for (type in REBUILT_CONTROLS) conf.addMessage(PlayArcConf.ARC_CONFS, supportedConf(type))
        val danmaku = if (StandInId.isOne(episode.cid)) ProtoMessage.build { it.setVarint(ArcConfsEntry.KEY, ConfType.EDITDM) } else supportedConf(ConfType.EDITDM)
        conf.addMessage(PlayArcConf.ARC_CONFS, danmaku)
    }

    private fun startDialog(text: String) = ProtoMessage.build { entry ->
        entry.setString(DialogMapEntry.KEY, START_PLAYING)
        entry.addMessage(DialogMapEntry.VALUE, ProtoMessage.build { dialog ->
            dialog.setVarint(Dialog.STYLE_TYPE, GuideStyle.SIMPLE_TEXT)
            dialog.addMessage(Dialog.BACKGROUND_INFO, ProtoMessage.build { it.setString(BackgroundInfo.DRAWABLE_COLOR, "#000000") })
            dialog.addMessage(Dialog.TITLE, ProtoMessage.build { it.setString(TextInfo.TEXT_COLOR, "#C9CCD0") })
            dialog.say(Dialog.TITLE, Dialog.SUBTITLE, text)
        })
    }

    /** Puts [found] in [reply] and lets the calls that follow know which region has the episode. */
    private fun play(reply: ProtoMessage, episode: EpisodeIds, region: Region, found: Playable, wanted: Wanted) {
        val unlocked = Unlocked(region, episode.id, episode.seasonId)
        if (wanted.download) RegionUnlock.rememberDownload(episode.cid, unlocked) else RegionUnlock.remember(episode.cid, unlocked)
        RegionCdn.apply(region, found.videos.values.flatten() + found.audios)
        if (!reply.has(PlayViewUniteReply.VOD_INFO)) reply.addMessage(PlayViewUniteReply.VOD_INFO, ByteArray(0))
        fill(checkNotNull(reply.message(PlayViewUniteReply.VOD_INFO)), found, wanted)
        RegionLimits.clear(reply)
    }

    private fun failure(regions: Collection<Region>, asked: Set<Region>, replies: Map<Region, RegionReply>): String =
        (listOf(FAILED) + failureLines(regions, asked, replies)).joinToString("\n")

    /** Why each asked region gave nothing, with a credential hint when one may help. With none asked, each of [regions] as unset. */
    private fun failureLines(regions: Collection<Region>, asked: Set<Region>, replies: Map<Region, RegionReply>): List<String> {
        if (asked.isEmpty()) return regions.map { "${it.label}：未设置解析服务器" }
        val reasons = asked.map { "${it.label}：${reason(replies[it])}" }
        val refused = replies.values.any { if (it is RegionReply.Refused) it.byServer else isPreview(it) }
        return if (refused && !regionCredential.value) reasons + CREDENTIAL_HINT else reasons
    }

    private fun reason(reply: RegionReply?): String = when {
        reply is RegionReply.Refused -> reply.reason
        isPreview(reply) -> "只有预览，可能需要大会员"
        else -> "没有可播放的视频流"
    }

    private fun isPreview(reply: RegionReply?): Boolean =
        reply is RegionReply.Ok && reply.body.run { optBoolean("is_preview") || optInt("is_preview") == 1 }

    /** Puts all of [text] in a dialog's title, keeping its color. The half-screen player draws no subtitle. */
    private fun ProtoMessage.say(title: Int, subtitle: Int, text: String) {
        if (!has(title)) addMessage(title, ByteArray(0))
        checkNotNull(message(title)).setString(TextInfo.TEXT, text)
        remove(subtitle)
    }

    private fun Api.playable(reply: RegionReply): Playable? = (reply as? RegionReply.Ok)?.takeUnless(::isPreview)?.let { read(it.body) }

    /** Null when no quality in [listed] has a stream with a URL. */
    private fun playable(
        body: JSONObject,
        listed: List<JSONObject>,
        streams: Map<Int, List<JSONObject>>,
        audios: JSONArray?,
        dimension: JSONObject? = null,
    ): Playable? {
        val formats = listed.distinctBy { it.optInt("quality") }
        val videos = formats.map { it.optInt("quality") }
            .mapNotNull { quality -> streams[quality]?.filter(::hasUrl)?.takeIf { it.isNotEmpty() }?.let { quality to it } }
            .toMap()
        return if (videos.isEmpty()) null else Playable(body, formats, videos, audios.objects().filter(::hasUrl), dimension)
    }

    private fun hasUrl(stream: JSONObject): Boolean {
        val backups = stream.optJSONArray("backup_url")
        val urls = listOf(stream.opt("base_url")) + (0 until (backups?.length() ?: 0)).map { backups?.opt(it) }
        return urls.any { it is String && HTTP_URL.containsMatchIn(it) }
    }

    /** Replaces the streams of [vod] with those of [found], in one codec when the wanted one or the server's covers every quality. */
    private fun fill(vod: ProtoMessage, found: Playable, wanted: Wanted) {
        val codec = listOfNotNull(wanted.codec, found.body.optLong("video_codecid"))
            .firstOrNull { id -> found.videos.values.all { entries -> entries.any { it.optLong("codecid") == id } } }
        val videos = found.videos.mapValues { (_, entries) -> entries.firstOrNull { it.optLong("codecid") == codec } ?: entries.first() }
        val requested = if (wanted.qn > 0) wanted.qn else found.body.optInt("quality")
        val quality = videos.keys.filter { it <= requested }.maxOrNull() ?: videos.keys.min()
        val audioIds = found.audios.map { it.optLong("id") }.filter { it > 0 }

        vod.remove(VodInfo.STREAM_LIST)
        vod.remove(VodInfo.DASH_AUDIO)
        // The refused reply's panel lists none of these streams.
        vod.remove(VodInfo.QN_PANEL)
        vod.setVarint(VodInfo.QUALITY, quality.toLong())
        vod.setString(VodInfo.FORMAT, found.formats.first { it.optInt("quality") == quality }.optString("format"))
        vod.setVarint(VodInfo.TIMELENGTH, found.body.optLong("timelength"))
        vod.setVarint(VodInfo.VIDEO_CODECID, videos.getValue(quality).optLong("codecid"))
        for (format in found.formats) {
            val video = videos[format.optInt("quality")]
            val info = ProtoMessage.build {
                it.writeJson(format, STREAM_INFO_FIELDS)
                if (video != null) {
                    it.setVarint(StreamInfo.INTACT, 1)
                    it.markStreamAvailable()
                }
            }
            vod.addMessage(
                VodInfo.STREAM_LIST,
                ProtoMessage.build { stream ->
                    stream.addMessage(Stream.STREAM_INFO, info)
                    if (video == null) return@build
                    stream.addMessage(
                        Stream.DASH_VIDEO,
                        ProtoMessage.build {
                            it.writeJson(video, DASH_VIDEO_FIELDS)
                            // A server may pair a low quality with a small track. Else the best one goes with all.
                            val audioId = video.optLong("audio_id").takeIf(audioIds::contains) ?: audioIds.maxOrNull()
                            if (audioId != null) it.setVarint(DashVideo.AUDIO_ID, audioId)
                        },
                    )
                },
            )
        }
        for (audio in found.audios) vod.addMessage(VodInfo.DASH_AUDIO, jsonMessage(audio, DASH_ITEM_FIELDS))
    }
}
