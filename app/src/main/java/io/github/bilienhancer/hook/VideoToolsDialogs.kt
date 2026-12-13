package io.github.bilienhancer.hook

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.bilienhancer.core.AiSummaryOutcome
import io.github.bilienhancer.core.CapturedPlayInfo
import io.github.bilienhancer.core.CapturedVideoMeta
import io.github.bilienhancer.core.DownloadOption
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.VideoToolsCodec
import io.github.bilienhancer.net.BiliWebHttp
import io.github.bilienhancer.net.DownloadCancelledException
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Native host-side dialogs for Video Tools:
 * - 「视频数据」: original cover preview + gallery save/URL copy + current video/audio stream stats + available tiers
 * - 「下载视频」: DASH tier picker up to 8K + parallel video/audio download + MediaMuxer MP4 export to Downloads
 * - 「AI 视频总结」: official WBI conclusion summary + clickable timestamp outline + clipboard copy
 */
internal object VideoToolsDialogs {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newCachedThreadPool { task -> Thread(task, "BiliEnhancer-video-io").apply { isDaemon = true } }
    private val downloading = AtomicBoolean(false)
    private const val PREVIEW_MAX_WIDTH = 1080
    private val ACCENT_COLOR = Color.parseColor("#FB7299")

    fun showVideoStats(
        activity: Activity,
        tracker: VideoToolsTracker,
        aiSummaryEnabled: Boolean,
        log: Logger,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val ctx = tracker.resolve(activity)
        if (ctx == null) {
            toast(activity, "请先播放视频，再打开视频数据")
            return
        }

        val dark = isNightMode(activity)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 8), dp(activity, 20), dp(activity, 12))
        }

        val titleText = ctx.meta?.title?.takeIf { it.isNotEmpty() }
        if (titleText != null) {
            root.addView(
                TextView(activity).apply {
                    text = titleText
                    textSize = 15f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextIsSelectable(true)
                    setPadding(0, dp(activity, 4), 0, dp(activity, 4))
                },
            )
        }
        val idLine = TextView(activity).apply {
            text = buildString {
                append(ctx.bvid)
                if (ctx.cid > 0L) append(" · cid ${ctx.cid}")
            }
            textSize = 12f
            setTextColor(secondaryColor(dark))
            setTextIsSelectable(true)
            setPadding(0, 0, 0, dp(activity, 10))
        }
        root.addView(idLine)

        // Cover section
        root.addView(sectionHeading(activity, "视频封面"))
        val coverStatus = infoLine(activity, "状态：获取中…", dark)
        val coverBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(coverStatus)
        }
        root.addView(coverBox)

        // Stream stats section
        root.addView(sectionHeading(activity, "流信息与码率统计"))
        val streamBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        root.addView(streamBox)

        if (ctx.playInfo != null) {
            renderPlayInfo(activity, streamBox, ctx.playInfo, dark)
        } else {
            streamBox.addView(infoLine(activity, "正在从接口拉取流信息…", dark))
        }

        val builder = AlertDialog.Builder(activity)
            .setTitle("视频数据")
            .setView(ScrollView(activity).apply { addView(root) })
            .setNegativeButton("关闭", null)
            .setPositiveButton("下载视频") { _, _ ->
                showDownload(activity, tracker, log)
            }
        if (aiSummaryEnabled) {
            builder.setNeutralButton("AI 视频总结") { _, _ ->
                showAiSummary(activity, tracker, log)
            }
        }
        val dialog = builder.create()
        dialog.show()

        val cookies = VideoDownloadExporter.readHostCookies(activity)
        val appContext = activity.applicationContext

        // Fetch cover (preferring cached coverUrl from ViewReply, else web-interface/view)
        io.execute {
            val meta = ctx.meta?.takeIf { it.coverUrl.isNotEmpty() }
                ?: BiliWebHttp.fetchViewMeta(ctx.bvid, cookies)?.also(tracker::onViewMeta)
            val coverUrl = meta?.coverUrl.orEmpty()
            val bytes = if (coverUrl.isNotEmpty()) BiliWebHttp.downloadCover(coverUrl) else null
            val bitmap = bytes?.let(::decodePreview)
            main.post {
                if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@post
                if (meta != null && ctx.cid <= 0L && meta.cid > 0L) {
                    idLine.text = "${ctx.bvid} · cid ${meta.cid}"
                }
                if (coverUrl.isEmpty() || bytes == null) {
                    coverStatus.text = "状态：获取封面失败"
                    return@post
                }
                val ext = VideoToolsCodec.coverExtension(coverUrl)
                val dims = bitmap?.let { "${it.width}×${it.height}" }.orEmpty()
                coverStatus.text = buildString {
                    append("格式：").append(ext.uppercase())
                    if (dims.isNotEmpty()) append(" · ").append(dims)
                    append(" · ").append(VideoToolsCodec.formatBytes(bytes.size.toLong()))
                }
                if (bitmap != null) {
                    coverBox.addView(
                        ImageView(activity).apply {
                            adjustViewBounds = true
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            setImageBitmap(bitmap)
                        },
                        LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                            topMargin = dp(activity, 6)
                            bottomMargin = dp(activity, 8)
                        },
                    )
                }
                coverBox.addView(
                    LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        addView(
                            compactButton(activity, "保存到相册") {
                                io.execute {
                                    val saved = VideoDownloadExporter.exportCoverToPictures(appContext, bytes, ctx.bvid, ext)
                                    main.post {
                                        val msg = saved.fold(
                                            onSuccess = { "已保存到 $it" },
                                            onFailure = { "保存封面失败：${it.message ?: it.javaClass.simpleName}" },
                                        )
                                        Toast.makeText(appContext, msg, Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(activity, 8) },
                        )
                        addView(
                            compactButton(activity, "复制链接") {
                                copyText(appContext, coverUrl, "已复制封面链接")
                            },
                            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
                        )
                    },
                )
            }
        }

        // If PlayViewUnite wasn't captured yet (e.g. feature enabled mid-session), fall back to web playurl
        if (ctx.playInfo == null) {
            io.execute {
                val resolvedCid = ctx.cid.takeIf { it > 0L }
                    ?: BiliWebHttp.fetchViewMeta(ctx.bvid, cookies)?.also(tracker::onViewMeta)?.cid
                    ?: 0L
                val optionsResult = if (resolvedCid > 0L) {
                    BiliWebHttp.fetchPlayUrlOptions(ctx.bvid, resolvedCid, cookies)
                } else {
                    Result.failure(IllegalStateException("未能获取视频 CID"))
                }
                main.post {
                    if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@post
                    streamBox.removeAllViews()
                    optionsResult.fold(
                        onSuccess = { options -> renderDownloadOptionsSummary(activity, streamBox, options, dark) },
                        onFailure = { err ->
                            streamBox.addView(infoLine(activity, "流信息获取失败：${err.message ?: err.javaClass.simpleName}", dark))
                        },
                    )
                }
            }
        }
    }

    fun showDownload(
        activity: Activity,
        tracker: VideoToolsTracker,
        log: Logger,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val ctx = tracker.resolve(activity)
        if (ctx == null) {
            toast(activity, "请先播放视频，再打开下载")
            return
        }

        val dark = isNightMode(activity)
        val statusText = TextView(activity).apply {
            text = "正在解析 ${ctx.bvid} 的可用画质…"
            textSize = 13f
            setTextColor(secondaryColor(dark))
            setPadding(0, dp(activity, 4), 0, dp(activity, 8))
        }
        val audioHint = TextView(activity).apply {
            textSize = 12f
            setTextColor(secondaryColor(dark))
            visibility = View.GONE
            setPadding(0, 0, 0, dp(activity, 8))
        }
        val buttonList = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 8), dp(activity, 20), dp(activity, 12))
            addView(statusText)
            addView(audioHint)
            addView(buttonList)
        }

        val activeCancel = AtomicReference<AtomicBoolean?>(null)
        val dialog = AlertDialog.Builder(activity)
            .setTitle("下载视频 · ${ctx.bvid}")
            .setView(ScrollView(activity).apply { addView(content) })
            .setNegativeButton("关闭", null)
            .setNeutralButton("取消下载", null)
            .create()

        dialog.setOnShowListener {
            val cancelBtn = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
            cancelBtn.visibility = View.GONE
            cancelBtn.setOnClickListener {
                activeCancel.get()?.set(true)
                statusText.text = "正在取消下载…"
                cancelBtn.isEnabled = false
            }
        }
        dialog.show()

        val appContext = activity.applicationContext
        val cookies = VideoDownloadExporter.readHostCookies(activity)

        io.execute {
            val meta = ctx.meta ?: BiliWebHttp.fetchViewMeta(ctx.bvid, cookies)?.also(tracker::onViewMeta)
            val cid = ctx.cid.takeIf { it > 0L } ?: meta?.cid ?: 0L
            val title = meta?.title.orEmpty()

            val webOptions = if (cid > 0L) {
                BiliWebHttp.fetchPlayUrlOptions(ctx.bvid, cid, cookies)
            } else {
                Result.failure(IllegalStateException("未能获取视频 CID"))
            }
            val options = webOptions.getOrNull()?.takeIf { it.isNotEmpty() }
                ?: ctx.playInfo?.let(VideoToolsCodec::optionsFromCaptured)?.takeIf { it.isNotEmpty() }
            val error = if (options == null) {
                webOptions.exceptionOrNull()?.message ?: "未找到可用的 DASH 视频流"
            } else {
                null
            }

            main.post {
                if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@post
                if (options.isNullOrEmpty()) {
                    statusText.text = "解析失败：$error"
                    return@post
                }
                val first = options.first()
                statusText.text = buildString {
                    append("共 ").append(options.size).append(" 个可选流")
                    if (title.isNotEmpty()) append(" · ").append(title)
                }
                audioHint.visibility = View.VISIBLE
                audioHint.text = if (first.audioUrls.isNotEmpty()) {
                    "混流音轨：${first.audioLabel}（${VideoToolsCodec.formatBitrate(first.audioBandwidth)}） · 输出至 Download/BiliEnhancer/"
                } else {
                    "该视频无独立音轨，将直接导出视频 MP4 至 Download/BiliEnhancer/"
                }

                val tierButtons = ArrayList<Button>(options.size)
                for (opt in options) {
                    val btn = Button(activity).apply {
                        isAllCaps = false
                        gravity = Gravity.START or Gravity.CENTER_VERTICAL
                        setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 14), dp(activity, 10))
                        text = buildString {
                            append(opt.description)
                            if (opt.codecId > 0) append(" · ").append(VideoToolsCodec.videoCodecShort(opt.codecId))
                            append("\n")
                            val details = buildList {
                                if (opt.width > 0 && opt.height > 0) add("${opt.width}×${opt.height}")
                                if (opt.bandwidth > 0L) add(VideoToolsCodec.formatBitrate(opt.bandwidth))
                                if (opt.frameRate.isNotBlank()) add("${opt.frameRate} fps")
                                if (opt.sizeBytes > 0L) add("约 ${VideoToolsCodec.formatBytes(opt.sizeBytes)}")
                            }
                            append(details.joinToString(" · ").ifEmpty { "导出 MP4" })
                        }
                        setOnClickListener {
                            startDownloadTask(
                                appContext = appContext,
                                activity = activity,
                                dialog = dialog,
                                bvid = ctx.bvid,
                                title = title,
                                option = opt,
                                statusText = statusText,
                                tierButtons = tierButtons,
                                activeCancel = activeCancel,
                                log = log,
                            )
                        }
                    }
                    tierButtons.add(btn)
                    buttonList.addView(
                        btn,
                        LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(activity, 6) },
                    )
                }
            }
        }
    }

    private fun startDownloadTask(
        appContext: Context,
        activity: Activity,
        dialog: AlertDialog,
        bvid: String,
        title: String,
        option: DownloadOption,
        statusText: TextView,
        tierButtons: List<Button>,
        activeCancel: AtomicReference<AtomicBoolean?>,
        log: Logger,
    ) {
        if (!downloading.compareAndSet(false, true)) {
            toast(appContext, "已有视频正在下载中，请稍候")
            return
        }
        val cancelled = AtomicBoolean(false)
        activeCancel.set(cancelled)
        tierButtons.forEach { it.isEnabled = false }
        val cancelBtn = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
        cancelBtn.visibility = View.VISIBLE
        cancelBtn.isEnabled = true

        fun updateStatus(message: String) {
            main.post {
                if (dialog.isShowing && !activity.isFinishing && !activity.isDestroyed) {
                    statusText.text = message
                }
            }
        }

        io.execute {
            val taskId = System.currentTimeMillis()
            val tempDir = File(appContext.cacheDir, "bilienhancer_dl").apply { mkdirs() }
            val videoTemp = File(tempDir, "${bvid}_v_$taskId.m4s")
            val audioTemp = File(tempDir, "${bvid}_a_$taskId.m4s")
            val muxTemp = File(tempDir, "${bvid}_mux_$taskId.mp4")

            try {
                updateStatus("准备下载 ${option.description}…")
                var videoPct = 0
                var audioPct = if (option.audioUrls.isEmpty()) 100 else 0
                val videoErr = AtomicReference<Throwable?>(null)
                val audioErr = AtomicReference<Throwable?>(null)

                fun reportProgress() {
                    if (cancelled.get()) return
                    val vLabel = if (videoPct >= 0) "$videoPct%" else "下载中"
                    val aLabel = if (audioPct >= 0) "$audioPct%" else "下载中"
                    updateStatus(
                        if (option.audioUrls.isNotEmpty()) {
                            "下载中：视频 $vLabel / 音频 $aLabel"
                        } else {
                            "下载中：视频 $vLabel"
                        },
                    )
                }

                val videoThread = Thread({
                    try {
                        BiliWebHttp.downloadStream(
                            urls = option.videoUrls,
                            dest = videoTemp,
                            cancelled = cancelled::get,
                        ) { pct, _, _ ->
                            videoPct = pct
                            reportProgress()
                        }
                    } catch (t: Throwable) {
                        videoErr.set(t)
                    }
                }, "BiliEnhancer-dl-video").apply { isDaemon = true }

                val audioThread = if (option.audioUrls.isNotEmpty()) {
                    Thread({
                        try {
                            BiliWebHttp.downloadStream(
                                urls = option.audioUrls,
                                dest = audioTemp,
                                cancelled = cancelled::get,
                            ) { pct, _, _ ->
                                audioPct = pct
                                reportProgress()
                            }
                        } catch (t: Throwable) {
                            audioErr.set(t)
                        }
                    }, "BiliEnhancer-dl-audio").apply { isDaemon = true }
                } else {
                    null
                }

                videoThread.start()
                audioThread?.start()
                videoThread.join()
                audioThread?.join()

                videoErr.get()?.let { throw it }
                audioErr.get()?.let { throw it }
                if (cancelled.get()) throw DownloadCancelledException()

                updateStatus("正在混流合成 MP4…")
                val muxed = VideoMediaMuxer.mux(
                    videoFile = videoTemp,
                    audioFile = audioTemp.takeIf { option.audioUrls.isNotEmpty() },
                    outFile = muxTemp,
                    cancelled = cancelled::get,
                    log = log,
                ).getOrThrow()

                updateStatus("正在导出至下载目录…")
                val fileName = VideoToolsCodec.buildExportFileName(title, bvid, option.qn, option.codecId)
                val savedPath = VideoDownloadExporter.exportVideoToDownloads(appContext, muxed, fileName).getOrThrow()
                log.info("video tools: exported $savedPath (${VideoToolsCodec.formatBytes(muxed.length())})")

                val doneMessage = "下载成功：$savedPath"
                updateStatus(doneMessage)
                main.post { Toast.makeText(appContext, doneMessage, Toast.LENGTH_LONG).show() }
            } catch (_: DownloadCancelledException) {
                updateStatus("已取消下载")
                main.post { Toast.makeText(appContext, "已取消下载", Toast.LENGTH_SHORT).show() }
            } catch (t: Throwable) {
                log.warn("video tools: download/mux failed for $bvid", t)
                val errMsg = "下载失败：${t.message ?: t.javaClass.simpleName}"
                updateStatus(errMsg)
                main.post { Toast.makeText(appContext, errMsg, Toast.LENGTH_LONG).show() }
            } finally {
                deleteQuietly(videoTemp)
                deleteQuietly(audioTemp)
                deleteQuietly(muxTemp)
                activeCancel.set(null)
                downloading.set(false)
                main.post {
                    if (dialog.isShowing && !activity.isFinishing && !activity.isDestroyed) {
                        tierButtons.forEach { it.isEnabled = true }
                        cancelBtn.visibility = View.GONE
                        cancelBtn.isEnabled = true
                    }
                }
            }
        }
    }

    fun showAiSummary(
        activity: Activity,
        tracker: VideoToolsTracker,
        log: Logger,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val ctx = tracker.resolve(activity)
        if (ctx == null) {
            toast(activity, "请先播放视频，再查看 AI 总结")
            return
        }

        val dark = isNightMode(activity)
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 8), dp(activity, 20), dp(activity, 12))
        }
        val statusLine = infoLine(activity, "正在拉取 AI 视频总结…", dark)
        container.addView(statusLine)

        val copyable = AtomicReference<String?>(null)
        val appContext = activity.applicationContext

        val dialog = AlertDialog.Builder(activity)
            .setTitle("AI 视频总结 · ${ctx.bvid}")
            .setView(ScrollView(activity).apply { addView(container) })
            .setNegativeButton("关闭", null)
            .setPositiveButton("复制总结", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val text = copyable.get()
                if (!text.isNullOrBlank()) {
                    copyText(appContext, text, "已复制 AI 总结")
                } else {
                    toast(appContext, "暂无可复制内容")
                }
            }
        }
        dialog.show()

        val cookies = VideoDownloadExporter.readHostCookies(activity)
        io.execute {
            val needMeta = ctx.cid <= 0L || (ctx.meta?.upMid ?: 0L) <= 0L
            val meta = if (needMeta) {
                BiliWebHttp.fetchViewMeta(ctx.bvid, cookies)?.also(tracker::onViewMeta) ?: ctx.meta
            } else {
                ctx.meta
            }
            val cid = ctx.cid.takeIf { it > 0L } ?: meta?.cid ?: 0L
            val upMid = meta?.upMid ?: 0L

            val outcome = when {
                cookies.isBlank() -> AiSummaryOutcome.Error("未检测到登录 Cookie，请先登录 B 站账号")
                cid <= 0L || upMid <= 0L -> AiSummaryOutcome.Error("获取视频元数据（cid / up_mid）失败")
                else -> BiliWebHttp.fetchAiSummary(ctx.bvid, cid, upMid, cookies)
            }
            log.info("video tools: ai summary ${ctx.bvid} -> ${outcome.javaClass.simpleName}")

            main.post {
                if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@post
                when (outcome) {
                    is AiSummaryOutcome.Success -> {
                        val res = outcome.result
                        copyable.set(VideoToolsCodec.formatAiSummaryText(res))
                        statusLine.text = meta?.title?.takeIf { it.isNotEmpty() } ?: "已获取 AI 视频总结（点击时间点可跳转）"
                        if (res.summary.isNotEmpty()) {
                            container.addView(sectionHeading(activity, "内容摘要"))
                            container.addView(
                                TextView(activity).apply {
                                    text = res.summary
                                    textSize = 14f
                                    setTextIsSelectable(true)
                                    setLineSpacing(dp(activity, 3).toFloat(), 1f)
                                    setPadding(0, dp(activity, 4), 0, dp(activity, 8))
                                },
                            )
                        }
                        if (res.sections.isNotEmpty()) {
                            container.addView(sectionHeading(activity, "分段大纲（点击时间可跳转）"))
                            for (sec in res.sections) {
                                if (sec.title.isNotEmpty()) {
                                    val ts = VideoToolsCodec.formatTimestamp(sec.timestampSec)
                                    container.addView(
                                        TextView(activity).apply {
                                            text = "[$ts] ${sec.title}"
                                            textSize = 14f
                                            setTypeface(typeface, Typeface.BOLD)
                                            setTextColor(ACCENT_COLOR)
                                            setPadding(0, dp(activity, 8), 0, dp(activity, 2))
                                            setOnClickListener {
                                                if (tracker.seekTo(activity, (sec.timestampSec * 1000L).toInt())) {
                                                    toast(appContext, "已跳转到 $ts")
                                                }
                                            }
                                        },
                                    )
                                }
                                for (part in sec.parts) {
                                    val ts = VideoToolsCodec.formatTimestamp(part.timestampSec)
                                    container.addView(
                                        TextView(activity).apply {
                                            text = "· [$ts] ${part.content}"
                                            textSize = 13f
                                            setLineSpacing(dp(activity, 2).toFloat(), 1f)
                                            setPadding(dp(activity, 8), dp(activity, 3), 0, dp(activity, 3))
                                            setOnClickListener {
                                                if (tracker.seekTo(activity, (part.timestampSec * 1000L).toInt())) {
                                                    toast(appContext, "已跳转到 $ts")
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    is AiSummaryOutcome.Unavailable -> statusLine.text = outcome.reason
                    is AiSummaryOutcome.Error -> statusLine.text = outcome.message
                }
            }
        }
    }

    private fun renderPlayInfo(activity: Activity, container: LinearLayout, play: CapturedPlayInfo, dark: Boolean) {
        val v = play.selectedVideo
        if (v != null) {
            container.addView(subHeading(activity, "当前视频流"))
            container.addView(statRow(activity, "当前画质", "${v.description.ifBlank { VideoToolsCodec.qualityLabel(v.quality) }} (QN ${v.quality})"))
            if (v.width > 0 && v.height > 0) {
                container.addView(statRow(activity, "分辨率", "${v.width} × ${v.height}"))
            }
            container.addView(statRow(activity, "视频码率", VideoToolsCodec.formatBitrate(v.bandwidth)))
            container.addView(statRow(activity, "视频编码", VideoToolsCodec.videoCodecLabel(v.codecId)))
            if (v.frameRate.isNotBlank()) container.addView(statRow(activity, "帧率", "${v.frameRate} fps"))
            if (v.sizeBytes > 0L) container.addView(statRow(activity, "视频大小", VideoToolsCodec.formatBytes(v.sizeBytes)))
            if (play.format.isNotBlank()) container.addView(statRow(activity, "封装格式", play.format))
        } else {
            container.addView(infoLine(activity, "当前视频流：未提供", dark))
        }

        val a = play.selectedAudio
        container.addView(subHeading(activity, "当前音频流"))
        if (a != null) {
            container.addView(statRow(activity, "音频档位", a.label))
            container.addView(statRow(activity, "音频码率", VideoToolsCodec.formatBitrate(a.bandwidth)))
            container.addView(statRow(activity, "音频编码", VideoToolsCodec.audioCodecLabel(a.codecId, a.id)))
            if (a.sizeBytes > 0L) container.addView(statRow(activity, "音频大小", VideoToolsCodec.formatBytes(a.sizeBytes)))
        } else {
            container.addView(infoLine(activity, "音频信息：响应未提供", dark))
        }

        val available = VideoToolsCodec.optionsFromCaptured(play)
        if (available.isNotEmpty()) {
            container.addView(subHeading(activity, "服务端返回的可选视频流（${available.size}）"))
            for (opt in available) {
                val summary = buildList {
                    add("${opt.description} (${VideoToolsCodec.videoCodecShort(opt.codecId)})")
                    if (opt.width > 0 && opt.height > 0) add("${opt.width}×${opt.height}")
                    if (opt.bandwidth > 0L) add(VideoToolsCodec.formatBitrate(opt.bandwidth))
                }.joinToString(" · ")
                container.addView(infoLine(activity, "· $summary", dark))
            }
        }
    }

    private fun renderDownloadOptionsSummary(
        activity: Activity,
        container: LinearLayout,
        options: List<DownloadOption>,
        dark: Boolean,
    ) {
        val top = options.first()
        container.addView(subHeading(activity, "最高可用画质"))
        container.addView(statRow(activity, "画质", "${top.description} (QN ${top.qn})"))
        if (top.width > 0 && top.height > 0) {
            container.addView(statRow(activity, "分辨率", "${top.width} × ${top.height}"))
        }
        container.addView(statRow(activity, "视频码率", VideoToolsCodec.formatBitrate(top.bandwidth)))
        container.addView(statRow(activity, "视频编码", VideoToolsCodec.videoCodecLabel(top.codecId)))
        if (top.frameRate.isNotBlank()) container.addView(statRow(activity, "帧率", "${top.frameRate} fps"))
        if (top.audioBandwidth > 0L) {
            container.addView(statRow(activity, "最高音轨", "${top.audioLabel} · ${VideoToolsCodec.formatBitrate(top.audioBandwidth)}"))
        }

        container.addView(subHeading(activity, "全部可用流（${options.size}）"))
        for (opt in options) {
            val summary = buildList {
                add("${opt.description} (${VideoToolsCodec.videoCodecShort(opt.codecId)})")
                if (opt.width > 0 && opt.height > 0) add("${opt.width}×${opt.height}")
                if (opt.bandwidth > 0L) add(VideoToolsCodec.formatBitrate(opt.bandwidth))
            }.joinToString(" · ")
            container.addView(infoLine(activity, "· $summary", dark))
        }
    }

    private fun decodePreview(bytes: ByteArray): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth > 0 && bounds.outWidth / (sample * 2) >= PREVIEW_MAX_WIDTH) {
            sample *= 2
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    private fun sectionHeading(context: Context, title: String) = TextView(context).apply {
        text = title
        textSize = 15f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(ACCENT_COLOR)
        setPadding(0, dp(context, 12), 0, dp(context, 4))
    }

    private fun subHeading(context: Context, title: String) = TextView(context).apply {
        text = title
        textSize = 14f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(context, 8), 0, dp(context, 2))
    }

    private fun statRow(context: Context, label: String, value: String) = TextView(context).apply {
        text = "$label：$value"
        textSize = 13.5f
        setTextIsSelectable(true)
        setPadding(0, dp(context, 2), 0, dp(context, 2))
    }

    private fun infoLine(context: Context, text: String, dark: Boolean) = TextView(context).apply {
        this.text = text
        textSize = 13f
        setTextColor(secondaryColor(dark))
        setTextIsSelectable(true)
        setPadding(0, dp(context, 2), 0, dp(context, 2))
    }

    private fun compactButton(context: Context, label: String, onClick: () -> Unit) = Button(context).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun copyText(context: Context, text: String, toastMessage: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("BiliEnhancer", text))
        toast(context, toastMessage)
    }

    private fun deleteQuietly(file: File) {
        try {
            if (file.exists()) file.delete()
        } catch (_: Throwable) {
        }
    }

    private fun toast(context: Context, message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    private fun isNightMode(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun secondaryColor(dark: Boolean): Int =
        if (dark) Color.rgb(185, 185, 192) else Color.rgb(95, 95, 102)

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()
}
