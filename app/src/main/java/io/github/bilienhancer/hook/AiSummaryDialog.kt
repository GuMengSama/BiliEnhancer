package io.github.bilienhancer.hook

import android.app.Activity
import android.app.AlertDialog
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.widget.LinearLayout
import io.github.bilienhancer.core.AiSummary
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.Spacing
import io.github.bilienhancer.core.Thrown
import io.github.bilienhancer.net.BiliWebHttp
import java.io.IOException

/** Shows Bilibili's AI summary of the video that [activity] plays. */
internal fun showAiSummary(activity: Activity, tracker: VideoToolsTracker, log: Logger) {
    if (activity.isGone) return
    val video = tracker.resolve(activity) ?: return activity.toast("先播放一个视频，再看 AI 总结")
    val app = activity.applicationContext
    var cid = video.cid
    val dialog = AiSummaryDialog(activity, video.meta?.title.orEmpty()) { ms -> tracker.seekTo(activity, video.bvid, cid, ms) }
    dialog.show()

    Background.run(
        work = {
            val cookies = hostCookies(app)
            val known = video.meta?.takeIf { it.upMid > 0 && maxOf(it.cid, video.cid) > 0 }
            val meta = known ?: if (cookies.isEmpty()) null else BiliWebHttp.fetchViewMeta(video.bvid, cookies)?.also(tracker::onViewMeta)
            val page = if (video.cid > 0) video.cid else meta?.cid ?: 0
            val summary = when {
                cookies.isEmpty() -> Result.failure(IOException("登录哔哩哔哩后才能看 AI 总结"))
                meta == null || meta.upMid <= 0 || page <= 0 -> Result.failure(IOException("没有拿到这个视频的信息，请稍后再试"))
                else -> BiliWebHttp.fetchAiSummary(video.bvid, page, meta.upMid, cookies)
            }
            log.info("video tools: ai summary -> ${summary.fold({ "${it.outline.size} points" }, { Thrown.describe(it) })}")
            page to summary
        },
        then = { (page, summary) ->
            cid = page
            dialog.fill(summary)
        },
    )
}

/** The window of an [AiSummary]. A tap on a line of the outline hands its moment to [seek], which says whether the player went there. */
internal class AiSummaryDialog(private val activity: Activity, title: String, private val seek: (ms: Long) -> Boolean) {
    private lateinit var body: LinearLayout
    private val window: AlertDialog = AlertDialog.Builder(activity)
        .setTitle(title.ifEmpty { "AI 总结" })
        .setView(activity.dialogPage { body = this })
        .setNegativeButton("关闭", null)
        .setPositiveButton("复制全文", null)
        .create()
    private val copy get() = window.getButton(AlertDialog.BUTTON_POSITIVE)

    fun show() {
        body.words("正在获取 AI 总结…")
        window.show()
        copy.isEnabled = false
    }

    fun fill(result: Result<AiSummary>) {
        if (activity.isGone || !window.isShowing) return
        body.removeAllViews()
        result.fold(::render) { body.words(it.message ?: "没有拿到 AI 总结") }
    }

    private fun render(summary: AiSummary) {
        if (summary.gist.isNotEmpty()) body.words(summary.gist).setTextIsSelectable(true)
        if (summary.outline.isNotEmpty()) body.words("点一行就跳到那一刻", size = 12f, above = Spacing.PART)
        summary.outline.forEach(::renderPoint)
        copy.isEnabled = true
        copy.setOnClickListener { activity.copy(summary.plainText(), "总结已复制") }
    }

    private fun renderPoint(point: AiSummary.Point) {
        val text = SpannableString("${point.clock}  ${point.text}")
        text.setSpan(ForegroundColorSpan(ACCENT_COLOR), 0, point.clock.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val line = body.words(text, bold = point.heading, above = if (point.heading) Spacing.PART else Spacing.TIGHT)
        line.setOnClickListener {
            activity.toast(if (seek(point.second * 1000)) "已跳到 ${point.clock}" else "跳不过去，播放的可能已经不是这个视频")
        }
    }
}
