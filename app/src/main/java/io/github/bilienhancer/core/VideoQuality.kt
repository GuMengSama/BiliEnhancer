package io.github.bilienhancer.core

import io.github.bilienhancer.core.Playerunite.DashVideo
import io.github.bilienhancer.core.Playerunite.LegacyPlayViewReq
import io.github.bilienhancer.core.Playerunite.MultiDashVideo
import io.github.bilienhancer.core.Playerunite.PlayViewUniteReply
import io.github.bilienhancer.core.Playerunite.PlayViewUniteReq
import io.github.bilienhancer.core.Playerunite.QnGroup
import io.github.bilienhancer.core.Playerunite.QnPanel
import io.github.bilienhancer.core.Playerunite.Stream
import io.github.bilienhancer.core.Playerunite.StreamInfo
import io.github.bilienhancer.core.Playerunite.VideoVod
import io.github.bilienhancer.core.Playerunite.VodInfo

internal object VideoQuality {
    private const val CAPABILITIES = 16L or 64L or 128L or 256L or 512L or 1024L or 2048L
    private val hdr = setOf(126, 129, 125)
    private val tiers = listOf(127, 126, 129, 125, 120, 112, 116, 80, 74, 64, 32, 16)
    // Kept separate from tiers so adding 129 does not shift persisted half/full IntSetting indices.
    private val choices = listOf(0, 127, 126, 125, 120, 112, 116, 80, 74, 64, 32, 16)
    val trial = BoolSetting("quality_trial", "无限试用会员画质", "请求试用并移除本地试用倒计时，仅对服务器实际下发的流有效。")
    val syncUi = BoolSetting("quality_sync_ui", "同步试用画质状态", "试用时将可播放的会员档位在清晰度面板中标为可用。", true)
    val highest = BoolSetting("quality_highest", "解锁最高码率", "请求 8K，优先选择 8K、杜比视界、HDR、4K，同档优先更高码率。", true)
    val avoidHdr = BoolSetting("quality_avoid_hdr", "避免 HDR / 杜比视界", "优先选用可播放的 SDR 档位，无 SDR 流时保留原选择。")
    val half = screenSetting("quality_half", "半屏默认清晰度")
    val full = screenSetting("quality_full", "全屏默认清晰度")

    private fun screenSetting(key: String, title: String) = IntSetting(key, title, choices.indices, 0) { index ->
        if (index == 0) "不锁定" else VideoToolsCodec.qualityLabel(choices[index])
    }

    fun target(fullscreen: Boolean): Int {
        val selected = choices[if (fullscreen) full.value else half.value]
        return if (avoidHdr.value && selected in hdr) 120 else selected
    }

    val steering get() = highest.value || avoidHdr.value || half.value != 0 || full.value != 0

    fun select(available: Collection<Int>, target: Int, current: Int): Int? {
        if (target == 0 && !highest.value && !(avoidHdr.value && current in hdr)) return null
        val candidates = tiers.filter { it in available && !(avoidHdr.value && it in hdr) }
        val desired = if (target == 0 && !highest.value) 120 else target
        if (desired in candidates) return desired
        val targetRank = tiers.indexOf(desired)
        return candidates.firstOrNull { desired == 0 || targetRank < 0 || tiers.indexOf(it) > targetRank }
            ?: candidates.lastOrNull()
    }

    private fun prepare(bytes: ByteArray, unite: Boolean): ByteArray? {
        val request = ProtoMessage.parse(bytes)
        val vod = if (unite) request.message(PlayViewUniteReq.VOD) ?: return null else request
        if ((vod.varint(VideoVod.DOWNLOAD) ?: 0) != 0L || request.isStory(unite)) return null
        if (trial.value && unite) vod.setVarint(VideoVod.IS_NEED_TRIAL, 1)
        val original = vod.varint(VideoVod.QN)?.toInt()
        val initial = if (original == target(true) && original != 0) original else target(false)
        val requested = when {
            highest.value -> 127
            initial > 0 -> initial
            avoidHdr.value && original in hdr -> 120
            else -> 0
        }
        if (requested > 0) vod.setVarint(VideoVod.QN, requested.toLong())
        if (requested > 0 || target(true) > 0) {
            vod.setVarint(VideoVod.FNVAL, (vod.varint(VideoVod.FNVAL) ?: 0) or CAPABILITIES)
            vod.setVarint(VideoVod.FOURK, 1)
        }
        return request.toByteArray()
    }

    private fun ProtoMessage.isStory(unite: Boolean): Boolean {
        fun story(field: Int) = string(field)?.contains("story", ignoreCase = true) == true
        if (!unite) return story(LegacyPlayViewReq.SPMID) || story(LegacyPlayViewReq.FROM_SPMID)
        return story(PlayViewUniteReq.SPMID) || story(PlayViewUniteReq.FROM_SPMID) || story(PlayViewUniteReq.FROM_SCENE) ||
            strings(PlayViewUniteReq.EXTRA_CONTENT).any { it.contains("story", ignoreCase = true) }
    }

    private fun editReply(bytes: ByteArray, unite: Boolean): ByteArray = ProtoMessage.edit(bytes) { reply ->
        val vod = reply.message(PlayViewUniteReply.VOD_INFO) ?: return@edit
        val streams = vod.messages(VodInfo.STREAM_LIST)
        val playable = linkedMapOf<Int, ProtoMessage>()
        val codecs = mutableMapOf<Int, MutableSet<Long>>()
        val entries = mutableListOf<Representation>()
        for ((index, stream) in streams.withIndex()) {
            val info = stream.message(Stream.STREAM_INFO) ?: continue
            val qn = info.varint(StreamInfo.QUALITY)?.toInt() ?: continue
            if ((info.varint(StreamInfo.ERR_CODE) ?: 0) != 0L) continue
            val single = stream.message(Stream.DASH_VIDEO)
            val multi = stream.message(Stream.MULTI_DASH_VIDEO)
            val videos = multi?.messages(MultiDashVideo.DASH_VIDEOS) ?: listOfNotNull(single)
            val valid = videos.withIndex().filter { it.value.hasUrl() }
            if (valid.isEmpty()) continue
            playable.putIfAbsent(qn, info)
            for (entry in valid) {
                val codec = entry.value.varint(DashVideo.CODECID)?.takeIf { it > 0 } ?: continue
                codecs.getOrPut(qn) { linkedSetOf() }.add(codec)
            }
            if (trial.value && syncUi.value) info.markAvailable()
            if (!highest.value) continue
            if (multi != null) {
                multi.prioritize(MultiDashVideo.DASH_VIDEOS, videos, valid.map { Representation(it.index, qn, it.value) })
            } else if (single != null) {
                entries.add(Representation(index, qn, single))
            }
        }
        if (playable.isEmpty()) return@edit
        if (unite && trial.value) {
            reply.remove(PlayViewUniteReply.QN_TRIAL_INFO)
            if (syncUi.value) vod.message(VodInfo.QN_PANEL)?.syncPanel(playable.keys)
        }
        if (highest.value) vod.prioritize(VodInfo.STREAM_LIST, streams, entries)
        val current = vod.varint(VodInfo.QUALITY)?.toInt() ?: 0
        val initial = if (!highest.value && current == target(true) && current != 0) current else target(false)
        val selected = select(playable.keys, initial, current) ?: return@edit
        if (selected != current) {
            vod.setVarint(VodInfo.QUALITY, selected.toLong())
            playable.getValue(selected).string(StreamInfo.FORMAT)?.let { vod.setString(VodInfo.FORMAT, it) }
            val available = codecs[selected].orEmpty()
            if (available.isNotEmpty() && vod.varint(VodInfo.VIDEO_CODECID) !in available) {
                vod.setVarint(VodInfo.VIDEO_CODECID, available.first())
            }
        }
    }

    private fun ProtoMessage.hasUrl() = !string(DashVideo.BASE_URL).isNullOrBlank() || strings(DashVideo.BACKUP_URL).any { it.isNotBlank() }

    private fun ProtoMessage.markAvailable() {
        if (bool(StreamInfo.NEED_VIP) != true) return
        remove(StreamInfo.NEED_VIP)
        setVarint(StreamInfo.VIP_FREE, 1)
    }

    private fun ProtoMessage.syncPanel(playable: Set<Int>) {
        fun available(info: ProtoMessage) = info.varint(StreamInfo.QUALITY)?.toInt() in playable
        for (item in messages(QnPanel.ITEMS)) {
            item.message(QnPanel.STREAM_INFO)?.takeIf(::available)?.markAvailable()
            val group = item.message(QnPanel.GROUP) ?: continue
            val infos = group.messages(QnGroup.STREAM_INFOS).filter(::available)
            if (infos.isEmpty()) continue
            infos.forEach { it.markAvailable() }
            if (group.bool(QnGroup.NEED_VIP) == true) {
                group.remove(QnGroup.NEED_VIP)
                group.setVarint(QnGroup.VIP_FREE, 1)
            }
        }
    }

    private data class Format(val qn: Int, val codec: Long, val width: Long, val height: Long, val fps: String)

    private class Representation(val index: Int, qn: Int, video: ProtoMessage) {
        val format = Format(qn, video.varint(DashVideo.CODECID) ?: 0, video.varint(DashVideo.WIDTH) ?: 0,
            video.varint(DashVideo.HEIGHT) ?: 0, video.string(DashVideo.FRAME_RATE).orEmpty())
        val bandwidth = video.varint(DashVideo.BANDWIDTH) ?: 0
    }

    private fun ProtoMessage.prioritize(field: Int, original: List<ProtoMessage>, entries: List<Representation>) {
        if (entries.size < 2) return
        val sorted = original.toMutableList()
        for (group in entries.groupBy { it.format }.values) {
            if (group.size < 2) continue
            val preferred = group.sortedByDescending { it.bandwidth }
            group.forEachIndexed { index, item -> sorted[item.index] = original[preferred[index].index] }
        }
        if (sorted == original) return
        remove(field)
        sorted.forEach { addMessage(field, it.toByteArray()) }
    }

    fun rule(rpc: String, unite: Boolean) = Rule.Moss(rpc, optional = !unite, prepare = { prepare(it, unite) }) { editReply(it, unite) }
}

internal val videoQuality = Feature(
    key = Features.VIDEO_QUALITY,
    title = "画质与码率增强",
    summary = "调整播放请求和清晰度策略。半屏、全屏指定的档位优先于自动择优。",
    category = Category.PLAYER,
    extraSettings = with(VideoQuality) { listOf(trial, syncUi, highest, avoidHdr, half, full) },
    rules = listOf(
        VideoQuality.rule("${Playerunite.SERVICE}/PlayViewUnite", unite = true),
        VideoQuality.rule("${Playerunite.PLAYURL_SERVICE}/PlayView", unite = false),
    ) + QualityRanges.rules,
)
