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
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.bilienhancer.core.AiSummaryOutcome
import io.github.bilienhancer.core.CapturedPlayInfo
import io.github.bilienhancer.core.DownloadOption
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.Spacing
import io.github.bilienhancer.core.VideoPartInfo
import io.github.bilienhancer.core.VideoToolsCodec
import io.github.bilienhancer.net.BiliWebHttp
import io.github.bilienhancer.net.DownloadCancelHandle
import io.github.bilienhancer.net.DownloadCancelledException
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.concurrent.CompletableFuture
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
    private var activeDownload: ActiveDownloadJob? = null
    private const val PREVIEW_MAX_EDGE = 1080
    private const val PREVIEW_MAX_PIXELS = 1080L * 1920
    private const val FOREGROUND_HINT = "下载期间请保持哔哩哔哩在前台，切后台可能被系统中断"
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
            setPadding(dp(activity, Spacing.SURFACE), dp(activity, Spacing.RELATED), dp(activity, Spacing.SURFACE), dp(activity, Spacing.PART))
        }

        val titleText = ctx.meta?.title?.takeIf { it.isNotEmpty() }
        if (titleText != null) {
            root.addView(
                TextView(activity).apply {
                    text = titleText
                    textSize = 15f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextIsSelectable(true)
                    setPadding(0, 0, 0, dp(activity, Spacing.TIGHT))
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

        val appContext = activity.applicationContext

        // Fetch cover (preferring cached coverUrl from ViewReply, else web-interface/view)
        io.execute {
            val cookies = VideoDownloadExporter.readHostCookies(appContext)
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
                            topMargin = dp(activity, Spacing.TIGHT)
                            bottomMargin = dp(activity, Spacing.PART)
                        },
                    )
                }
                val canSaveCoverToGallery = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
                    VideoDownloadExporter.checkLegacyStorageAccess(activity)
                coverBox.addView(
                    LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        addView(
                            compactButton(activity, if (canSaveCoverToGallery) "保存到相册" else "保存到应用目录") {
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
                            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(activity, Spacing.RELATED) },
                        )
                        addView(
                            compactButton(activity, "复制链接") {
                                copyText(appContext, coverUrl, "已复制封面链接")
                            },
                            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
                        )
                    },
                )
                if (!canSaveCoverToGallery) {
                    coverBox.addView(infoLine(activity, "未授予存储权限，封面将保存到应用专属图片目录", dark))
                }
            }
        }

        // If PlayViewUnite wasn't captured yet (e.g. feature enabled mid-session), fall back to web playurl
        if (ctx.playInfo == null) {
            io.execute {
                val cookies = VideoDownloadExporter.readHostCookies(appContext)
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
        activeDownload?.let { job ->
            DownloadUi(activity, job.bvid).attach(job)
            return
        }
        val appContext = activity.applicationContext
        val interruptedNotice = VideoDownloadExporter.consumeInterruptedDownload(downloadTempDir(appContext))
        if (interruptedNotice != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            io.execute { VideoDownloadExporter.cleanLegacyTempFiles(appContext) }
        }
        val ctx = tracker.resolve(activity)
        if (ctx == null) {
            if (interruptedNotice != null) {
                Toast.makeText(appContext, interruptedNotice, Toast.LENGTH_LONG).show()
            } else {
                toast(activity, "请先播放视频，再打开下载")
            }
            return
        }
        val ui = WeakReference(DownloadUi(activity, ctx.bvid, interruptedNotice))
        io.execute {
            val cookies = VideoDownloadExporter.readHostCookies(appContext)
            val cachedMeta = ctx.meta
            val needsWebMeta = cachedMeta == null ||
                (ctx.cid > 0L && (cachedMeta.parts.isEmpty() || cachedMeta.parts.none { it.cid == ctx.cid }))
            val meta = if (needsWebMeta) {
                BiliWebHttp.fetchViewMeta(ctx.bvid, cookies)?.also(tracker::onViewMeta) ?: cachedMeta
            } else {
                cachedMeta
            }
            val cid = ctx.cid.takeIf { it > 0L } ?: meta?.cid ?: 0L
            val part = meta?.multiPartFor(cid)
            val webOptions = if (cid > 0L) {
                BiliWebHttp.fetchPlayUrlOptions(ctx.bvid, cid, cookies)
            } else {
                Result.failure(IllegalStateException("未能获取视频 CID"))
            }
            val options = webOptions.getOrNull()?.takeIf { it.isNotEmpty() }
                ?: ctx.playInfo?.let(VideoToolsCodec::optionsFromCaptured).orEmpty()
            val error = webOptions.exceptionOrNull()?.message ?: "未找到可用的 DASH 视频流"
            main.post { ui.get()?.showOptions(meta?.title.orEmpty(), part, options, error, log) }
        }
    }

    internal data class DownloadStatus(val message: String, val percent: Int = -1) {
        fun render(text: TextView, bar: ProgressBar) {
            text.text = message
            bar.isIndeterminate = percent < 0
            if (percent >= 0) bar.setProgress(percent, true)
        }
    }

    internal fun downloadProgress(video: Int, audio: Int?): DownloadStatus {
        fun label(percent: Int): String = if (percent >= 0) "$percent%" else "下载中"
        val suffix = if (audio != null) " / 音频 ${label(audio)}" else ""
        return DownloadStatus("下载中：视频 ${label(video)}$suffix", minOf(video, audio ?: video))
    }

    private class DownloadUi(
        private val activity: Activity,
        private val bvid: String,
        interruptedNotice: String? = null,
    ) {
        private val dark = isNightMode(activity)
        private val interruptedBanner = TextView(activity).apply {
            text = interruptedNotice.orEmpty()
            textSize = 13f
            setTextColor(ACCENT_COLOR)
            visibility = if (interruptedNotice != null) View.VISIBLE else View.GONE
            setPadding(0, 0, 0, dp(activity, Spacing.RELATED))
        }
        private val statusText = TextView(activity).apply {
            text = "正在解析 $bvid 的可用画质…"
            textSize = 13f
            setTextColor(secondaryColor(dark))
            setPadding(0, 0, 0, dp(activity, Spacing.TIGHT))
        }
        private val progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            visibility = View.GONE
        }
        private val audioHint = TextView(activity).apply {
            textSize = 12f
            setTextColor(secondaryColor(dark))
            visibility = View.GONE
            setPadding(0, 0, 0, dp(activity, Spacing.PART - Spacing.RELATED))
        }
        private val buttonList = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        private val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, Spacing.SURFACE), dp(activity, Spacing.RELATED), dp(activity, Spacing.SURFACE), dp(activity, Spacing.PART))
            addView(interruptedBanner)
            addView(statusText)
            addView(progressBar, MATCH_PARENT, WRAP_CONTENT)
            addView(audioHint)
            addView(buttonList)
        }
        private val dialog = AlertDialog.Builder(activity)
            .setTitle("下载视频 · $bvid")
            .setView(ScrollView(activity).apply { addView(content) })
            .setNegativeButton("关闭", null)
            .setNeutralButton("取消下载", null)
            .show()
        private val cancelButton = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
        private var attached: ActiveDownloadJob? = null
        private val visible: Boolean get() = dialog.isShowing && !activity.isFinishing && !activity.isDestroyed

        init {
            cancelButton.visibility = View.GONE
            cancelButton.setOnClickListener { attached?.cancel() }
            dialog.setOnDismissListener {
                attached?.detach(this)
                attached = null
            }
        }

        fun attach(job: ActiveDownloadJob) {
            if (!visible) return
            val partSuffix = if (job.partNumber > 0) " · P${job.partNumber}" else ""
            dialog.setTitle("下载视频 · ${job.bvid}$partSuffix")
            if (job.bvid != bvid) {
                buttonList.removeAllViews()
            }
            if (buttonList.childCount == 0) {
                audioHint.visibility = View.VISIBLE
                val partLabel = VideoToolsCodec.formatPartLabel(job.partNumber, job.partTitle)
                audioHint.text = buildString {
                    append(job.title.ifBlank { job.bvid })
                    if (partLabel.isNotEmpty()) append(" · ").append(partLabel)
                    append("\n").append(FOREGROUND_HINT)
                }
                buttonList.addView(Button(activity).apply {
                    text = job.description
                    isEnabled = false
                })
            }
            attached = job
            job.attach(this)
        }

        fun render(job: ActiveDownloadJob) {
            if (attached !== job || !visible) return
            val running = activeDownload === job
            val status = if (running && job.userCancelled.get()) DownloadStatus("正在取消下载…") else job.status.get()
            progressBar.visibility = if (running) View.VISIBLE else View.GONE
            status.render(statusText, progressBar)
            cancelButton.visibility = if (running) View.VISIBLE else View.GONE
            cancelButton.isEnabled = running && !job.userCancelled.get()
            for (index in 0 until buttonList.childCount) {
                val button = buttonList.getChildAt(index)
                button.isEnabled = !running && button.hasOnClickListeners()
            }
            if (!running) attached = null
        }

        fun showOptions(title: String, part: VideoPartInfo?, options: List<DownloadOption>, error: String, log: Logger) {
            if (!visible) return
            activeDownload?.let {
                attach(it)
                return
            }
            if (part != null) {
                dialog.setTitle("下载视频 · $bvid · P${part.page}")
            }
            if (options.isEmpty()) {
                statusText.text = "解析失败：$error"
                return
            }
            val first = options.first()
            val partLabel = if (part != null) VideoToolsCodec.formatPartLabel(part.page, part.part) else ""
            statusText.text = buildString {
                append("共 ").append(options.size).append(" 个可选流")
                if (title.isNotEmpty()) append(" · ").append(title)
                if (partLabel.isNotEmpty()) append("\n当前分 P：").append(partLabel)
            }
            audioHint.visibility = View.VISIBLE
            val destination = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q || VideoDownloadExporter.checkLegacyStorageAccess(activity)) {
                "Download/BiliEnhancer/"
            } else {
                "应用专属下载目录（未授予存储权限）"
            }
            audioHint.text = "${VideoToolsCodec.formatDownloadAudioHint(first, destination)}\n$FOREGROUND_HINT"
            for (option in options) {
                val unsupported = VideoToolsCodec.mp4MuxUnsupportedReason(option, Build.VERSION.SDK_INT)
                val button = Button(activity).apply {
                    isAllCaps = false
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    setPadding(dp(activity, Spacing.PART), dp(activity, Spacing.RELATED), dp(activity, Spacing.PART), dp(activity, Spacing.RELATED))
                    text = buildString {
                        append(option.description)
                        if (option.codecId > 0) append(" · ").append(VideoToolsCodec.videoCodecShort(option.codecId))
                        append("\n")
                        val details = buildList {
                            if (option.width > 0 && option.height > 0) add("${option.width}×${option.height}")
                            if (option.bandwidth > 0L) add(VideoToolsCodec.formatBitrate(option.bandwidth))
                            if (option.frameRate.isNotBlank()) add("${option.frameRate} fps")
                            if (option.sizeBytes > 0L) add("约 ${VideoToolsCodec.formatBytes(option.sizeBytes)}")
                        }
                        append(details.joinToString(" · ").ifEmpty { "导出 MP4" })
                        (unsupported ?: VideoToolsCodec.mp4MuxWarning(option, Build.VERSION.SDK_INT))?.let { append("\n").append(it) }
                    }
                    if (unsupported != null) {
                        isEnabled = false
                    } else {
                        setOnClickListener {
                            attach(
                                activeDownload ?: startDownloadTask(
                                    activity.applicationContext,
                                    bvid,
                                    title,
                                    part?.page ?: 0,
                                    part?.part.orEmpty(),
                                    option,
                                    log,
                                ),
                            )
                        }
                    }
                }
                buttonList.addView(button, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    topMargin = dp(activity, Spacing.RELATED)
                })
            }
        }
    }

    private class ActiveDownloadJob(
        val bvid: String,
        val title: String,
        val partNumber: Int,
        val partTitle: String,
        val description: String,
    ) {
        val cancelHandle = DownloadCancelHandle()
        val userCancelled = AtomicBoolean(false)
        val status = AtomicReference(DownloadStatus("准备下载 $description…"))
        private val listeners = mutableListOf<WeakReference<DownloadUi>>()

        fun attach(ui: DownloadUi) {
            listeners.add(WeakReference(ui))
            ui.render(this)
        }

        fun detach(ui: DownloadUi) {
            listeners.removeAll { it.get() == null || it.get() === ui }
        }

        fun cancel() {
            if (activeDownload !== this || !userCancelled.compareAndSet(false, true)) return
            cancelHandle.cancel()
            notifyListeners()
        }

        fun update(next: DownloadStatus) {
            if (status.getAndSet(next) != next) main.post { notifyListeners() }
        }

        fun finish(message: String) {
            status.set(DownloadStatus(message))
            activeDownload = null
            notifyListeners()
            listeners.clear()
        }

        private fun notifyListeners() {
            listeners.forEach { it.get()?.render(this) }
        }
    }

    private fun startDownloadTask(
        appContext: Context,
        bvid: String,
        title: String,
        partNumber: Int,
        partTitle: String,
        option: DownloadOption,
        log: Logger,
    ): ActiveDownloadJob {
        val job = ActiveDownloadJob(bvid, title, partNumber, partTitle, option.description)
        activeDownload = job
        io.execute {
            val message = try {
                val savedPath = downloadAndExport(appContext, job, option, log)
                log.info("video tools: export completed")
                "下载成功：$savedPath"
            } catch (error: Throwable) {
                if (job.userCancelled.get() || error is DownloadCancelledException) {
                    "已取消下载"
                } else {
                    log.warn("video tools: download/mux failed", error)
                    "下载失败：${error.message ?: error.javaClass.simpleName}"
                }
            }
            main.post {
                job.finish(message)
                Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
            }
        }
        return job
    }

    private fun downloadTempDir(context: Context): File = File(context.cacheDir, "bilienhancer_dl")

    private fun downloadAndExport(context: Context, job: ActiveDownloadJob, option: DownloadOption, log: Logger): String {
        val cacheDir = context.cacheDir
        val tempDir = downloadTempDir(context)
        if (!tempDir.isDirectory && !tempDir.mkdirs()) throw IOException("无法创建下载缓存目录")
        VideoDownloadExporter.clearDownloadTemp(tempDir)
        val available = StatFs(cacheDir.absolutePath).availableBytes
        val size = option.sizeBytes.coerceIn(0L, Long.MAX_VALUE / 2)
        val required = maxOf(64L * 1024 * 1024, size * 2)
        if (available < required) throw IOException("存储空间不足，至少需要 ${VideoToolsCodec.formatBytes(required)} 可用空间")
        val markerLabel = listOfNotNull(
            job.title.takeIf { it.isNotBlank() }?.take(24),
            VideoToolsCodec.formatPartLabel(job.partNumber, job.partTitle).takeIf { it.isNotEmpty() }?.take(20),
            option.description.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        VideoDownloadExporter.markDownloadStarted(tempDir, markerLabel)
        val videoTemp = File(tempDir, "video.m4s")
        val audioTemp = File(tempDir, "audio.m4s").takeIf { option.audioUrls.isNotEmpty() }
        val muxTemp = File(tempDir, "output.mp4")
        val cancelled = job.cancelHandle::isCancelled
        try {
            if (cancelled()) throw DownloadCancelledException()
            downloadStreams(job, option, videoTemp, audioTemp)
            job.update(DownloadStatus("正在混流合成 MP4…"))
            val fileName = VideoToolsCodec.buildExportFileName(
                job.title,
                job.bvid,
                option.qn,
                option.codecId,
                job.partNumber,
                job.partTitle,
            )
            val expectAudio = option.audioUrls.isNotEmpty()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                return VideoDownloadExporter.muxVideoDirectlyToDownloads(context, fileName, cancelled) { descriptor ->
                    VideoMediaMuxer.muxToFd(videoTemp, audioTemp, descriptor, expectAudio, cancelled, log)
                }.getOrThrow()
            }
            val muxed = VideoMediaMuxer.mux(videoTemp, audioTemp, muxTemp, expectAudio, cancelled, log).getOrThrow()
            deleteQuietly(videoTemp)
            audioTemp?.let(::deleteQuietly)
            job.update(DownloadStatus("正在导出至下载目录…"))
            return VideoDownloadExporter.exportVideoToDownloads(context, muxed, fileName, cancelled).getOrThrow()
        } finally {
            VideoDownloadExporter.clearDownloadTemp(tempDir)
        }
    }

    private fun downloadStreams(job: ActiveDownloadJob, option: DownloadOption, videoTemp: File, audioTemp: File?) {
        var videoPct = -1
        var audioPct = if (audioTemp != null) -1 else null
        val failure = AtomicReference<Throwable?>(null)
        fun download(urls: List<String>, dest: File) {
            try {
                BiliWebHttp.downloadStream(urls, dest, job.cancelHandle) { percent, _, _ ->
                    synchronized(job) {
                        if (dest == videoTemp) videoPct = percent else audioPct = percent
                        if (!job.cancelHandle.isCancelled()) job.update(downloadProgress(videoPct, audioPct))
                    }
                }
            } catch (error: Throwable) {
                if (error !is DownloadCancelledException) failure.compareAndSet(null, error)
                job.cancelHandle.cancel()
            }
        }
        val audio = audioTemp?.let { CompletableFuture.runAsync({ download(option.audioUrls, it) }, io) }
        download(option.videoUrls, videoTemp)
        audio?.join()
        if (job.userCancelled.get()) throw DownloadCancelledException()
        failure.get()?.let { throw it }
        if (job.cancelHandle.isCancelled()) throw DownloadCancelledException()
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
            setPadding(dp(activity, Spacing.SURFACE), dp(activity, Spacing.RELATED), dp(activity, Spacing.SURFACE), dp(activity, Spacing.PART))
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

        io.execute {
            val cookies = VideoDownloadExporter.readHostCookies(appContext)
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
            log.info("video tools: ai summary -> ${outcome.javaClass.simpleName}")

            main.post {
                if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@post
                when (outcome) {
                    is AiSummaryOutcome.Success -> {
                        fun seek(timestampSec: Long, timestamp: String) {
                            when {
                                timestampSec !in 0L..(Int.MAX_VALUE / 1000L) -> toast(appContext, "时间点超出可跳转范围")
                                tracker.seekTo(activity, ctx.bvid, cid, timestampSec * 1000L) -> toast(appContext, "已跳转到 $timestamp")
                                else -> toast(appContext, "播放内容已切换或播放器不可用，已跳过跳转")
                            }
                        }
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
                                            setPadding(0, dp(activity, Spacing.RELATED), 0, 0)
                                            setOnClickListener { seek(sec.timestampSec, ts) }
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
                                            setPadding(dp(activity, Spacing.RELATED), dp(activity, Spacing.TIGHT), 0, dp(activity, Spacing.TIGHT))
                                            setOnClickListener { seek(part.timestampSec, ts) }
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
        } else if (play.selectedQuality > 0) {
            container.addView(subHeading(activity, "当前视频流"))
            container.addView(statRow(activity, "当前画质", "${VideoToolsCodec.qualityLabel(play.selectedQuality)} (QN ${play.selectedQuality})"))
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
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        while (true) {
            val width = (bounds.outWidth.toLong() + sample - 1) / sample
            val height = (bounds.outHeight.toLong() + sample - 1) / sample
            if (width <= PREVIEW_MAX_EDGE && height <= PREVIEW_MAX_EDGE && width * height <= PREVIEW_MAX_PIXELS) break
            sample *= 2
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return@runCatching null
        if (bitmap.width > PREVIEW_MAX_EDGE || bitmap.height > PREVIEW_MAX_EDGE ||
            bitmap.width.toLong() * bitmap.height > PREVIEW_MAX_PIXELS
        ) {
            bitmap.recycle()
            return@runCatching null
        }
        bitmap
    }.getOrNull()

    private fun sectionHeading(context: Context, title: String) = TextView(context).apply {
        text = title
        textSize = 15f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(ACCENT_COLOR)
        setPadding(0, dp(context, Spacing.PART), 0, dp(context, Spacing.TIGHT))
    }

    private fun subHeading(context: Context, title: String) = TextView(context).apply {
        text = title
        textSize = 14f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(context, Spacing.RELATED), 0, dp(context, Spacing.TIGHT))
    }

    private fun statRow(context: Context, label: String, value: String) = TextView(context).apply {
        text = "$label：$value"
        textSize = 13.5f
        setTextIsSelectable(true)
        setPadding(0, dp(context, Spacing.TIGHT), 0, dp(context, Spacing.TIGHT))
    }

    private fun infoLine(context: Context, text: String, dark: Boolean) = TextView(context).apply {
        this.text = text
        textSize = 13f
        setTextColor(secondaryColor(dark))
        setTextIsSelectable(true)
        setPadding(0, dp(context, Spacing.TIGHT), 0, dp(context, Spacing.TIGHT))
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
