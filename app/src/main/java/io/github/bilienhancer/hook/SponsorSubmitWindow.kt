package io.github.bilienhancer.hook

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import io.github.bilienhancer.core.Draft
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.MarkKind
import io.github.bilienhancer.core.NewSegment
import io.github.bilienhancer.core.PrivateId
import io.github.bilienhancer.core.RawSegment
import io.github.bilienhancer.core.Sent
import io.github.bilienhancer.core.Spacing
import io.github.bilienhancer.core.SponsorBlock
import io.github.bilienhancer.core.Submission
import io.github.bilienhancer.core.Timecode
import io.github.bilienhancer.core.VideoPage
import io.github.bilienhancer.core.span
import io.github.bilienhancer.net.SponsorHttp
import java.util.Collections
import java.util.WeakHashMap

/** What the person filled in for [page] and has not sent yet. It outlives the window, which a preview closes. Only for the main thread. */
private class Drafts(private val page: VideoPage) {
    val list = ArrayList<Draft>()
    var sending = false

    /** Those that opened on them. Weakly held, because a window does not hear that its Activity was destroyed. */
    val windows: MutableSet<SubmitWindow> = Collections.newSetFromMap(WeakHashMap())

    /** Forgets the page once nothing is left of it. */
    fun tidy() {
        if (list.isEmpty() && !sending) byPage.remove(page, this)
    }

    companion object {
        private const val PAGES = 16
        private val byPage = LinkedHashMap<VideoPage, Drafts>(PAGES, 0.75f, true)

        /** The page left alone the longest makes room for a new one, unless its request is still on its way. */
        fun of(page: VideoPage): Drafts = byPage.getOrPut(page) {
            if (byPage.size >= PAGES) byPage.entries.firstOrNull { !it.value.sending }?.let { byPage.remove(it.key) }
            Drafts(page)
        }
    }
}

/** Where the person marks segments of [page] and sends them in. [known] are the marks that are there already, null until they are looked up. */
internal class SubmitWindow(
    private val activity: Activity,
    private val page: ReviewedPage,
    private val ids: SponsorUserIdStore,
    private val log: Logger,
    private val known: () -> Result<List<RawSegment>>?,
) {
    private val drafts = Drafts.of(page.start.page)
    private val lengthSec = page.start.durationMs.takeIf { it > 0 }?.let { it / 1000.0 }
    private lateinit var body: LinearLayout
    private val window: AlertDialog = AlertDialog.Builder(activity)
        .setTitle("标记片段")
        .setView(activity.dialogPage { body = this })
        .setNegativeButton("关闭", null)
        .setPositiveButton("提交", null)
        .create()
    private var question: AlertDialog? = null
    private val submit get() = window.getButton(AlertDialog.BUTTON_POSITIVE)

    fun show() {
        if (activity.isGone) return
        if (drafts.list.isEmpty()) drafts.list += Draft(page.start.positionMs)
        draw()
        window.show()
        // Set after show(): the builder's own listener would close the window on every tap.
        submit.setOnClickListener { review() }
        submit.isEnabled = !drafts.sending
        window.setOnDismissListener { drafts.tidy() }
        drafts.windows += this
    }

    private fun draw(): Unit = with(body) {
        removeAllViews()
        words("提交后所有人都能看到。时间写成 1:23.5，或者直接写秒数。", size = 12f)
        words(listOfNotNull(page.start.bvid, lengthSec?.let { "视频长 ${Timecode.precise(page.start.durationMs)}" }).joinToString("，"), size = 12f, above = 0)
        if (PrivateId.isWeak(ids.resolve(activity))) words(PrivateId.WEAK_NOTE, size = 12f)
        drafts.list.forEachIndexed(::drawDraft)
        push("再加一段") {
            drafts.list += Draft(page.position() ?: page.start.positionMs)
            draw()
        }
    }

    private fun drawDraft(at: Int, draft: Draft): Unit = with(body) {
        line {
            stretch(words("第 ${at + 1} 段", size = 15f, bold = true, above = Spacing.PART))
            push("去掉", narrow = true) {
                drafts.list.remove(draft)
                draw()
            }
        }
        line {
            push("${draft.kind.label} ▾") { chooseKind(draft) }
            if (draft.kind.offered.size > 1) {
                push("${MarkKind.actionLabel(draft.action, draft.kind.key)} ⇄") {
                    draft.switchAction()
                    draw()
                }
            }
        }
        if (draft.action == SponsorBlock.ACTION_FULL) return@with
        val isMoment = draft.action == SponsorBlock.ACTION_POI
        time(if (isMoment) "在" else "从", draft.from) { draft.from = it }
        if (!isMoment) time("到", draft.to) { draft.to = it }
        push("跳过去看看") { preview(draft) }
    }

    private fun LinearLayout.time(label: String, typed: String, onType: (String) -> Unit) = line {
        words(label, above = Spacing.TIGHT)
        val field = EditText(context)
        field.setText(typed)
        field.inputType = InputType.TYPE_CLASS_TEXT
        field.isSingleLine = true
        field.doOnTextChanged { onType(field.text.toString()) }
        addView(field)
        stretch(field)
        push("用现在的位置", narrow = true) {
            val now = page.position()
            if (now == null) activity.toast("播放的已经不是这个视频了") else field.setText(Timecode.precise(now))
        }
    }

    private fun chooseKind(draft: Draft) {
        AlertDialog.Builder(activity)
            .setTitle("这一段是什么")
            .setItems(MarkKind.all.map { it.label }.toTypedArray()) { _, at ->
                draft.kind = MarkKind.all[at]
                draw()
            }
            .show()
    }

    private fun preview(draft: Draft) {
        val start = Timecode.parse(draft.from)
        when {
            start == null -> activity.toast("先填好开始的时间")
            page.seek((start * 1000).toLong()) -> {
                window.close(activity)
                activity.toast("填好的内容还在，回到这里可以接着改", long = true)
            }
            else -> activity.toast("跳不过去，播放的可能已经不是这个视频")
        }
    }

    /** Sends what is filled in, or first asks about what speaks against it. */
    private fun review() {
        if (question?.isShowing == true) return
        val filled = drafts.list.toList()
        val segments = Submission(lengthSec).prepare(filled).getOrElse { return activity.toast(it.message.orEmpty(), long = true) }
        val doubts = doubtsAbout(segments)
        if (doubts.isEmpty()) return send(filled, segments)
        question = AlertDialog.Builder(activity)
            .setTitle("还要提交吗？")
            .setMessage(doubts.joinToString("\n\n"))
            .setNegativeButton("再看看", null)
            .setPositiveButton("照样提交") { _, _ -> send(filled, segments) }
            .show()
    }

    private fun doubtsAbout(segments: List<NewSegment>): List<String> = buildList {
        if (PrivateId.isWeak(ids.resolve(activity))) add("你的私人 ID 太短，服务器多半不收。")
        if (page.position() == null) add("播放器里已经不是这个视频了，这些片段会记在 ${page.start.bvid} 名下。")
        val marks = known()?.getOrNull()
        if (marks == null) add("还没有查到别人标过的片段，不知道会不会重复。")
        for (segment in segments) {
            val twin = Submission.twinOf(segment, marks.orEmpty()) ?: continue
            val label = MarkKind.of(twin.category)?.label ?: twin.category
            add("已经有人标过差不多的一段：$label，${twin.span()}，${twin.votes} 票。重复提交可能会降低你的信誉。")
        }
    }

    private fun send(filled: List<Draft>, segments: List<NewSegment>) {
        if (drafts.sending) return activity.toast("上一次还没提交完，等一下")
        // Another window of this page may have sent them while this one asked.
        if (!drafts.list.containsAll(filled)) return
        drafts.sending = true
        submit.isEnabled = false
        val app = activity.applicationContext
        val (video, bvid) = page.start
        val me = ids.resolve(activity)
        val sentAs = filled.associateWith(Draft::content)
        Background.run({ SponsorHttp.api.submit(bvid, video.cid, lengthSec ?: 0.0, segments, me) }) { sent ->
            log.info("sponsor: submit of ${segments.size} ${sent.outcome}")
            drafts.sending = false
            app.toast(sent.problem ?: "已提交，谢谢你帮大家省时间", long = true)
            if (sent == Sent.Accepted) {
                // One that was edited in the meantime is a new one.
                drafts.list.removeAll { it.content == sentAs[it] }
                drafts.tidy()
                page.refresh()
            }
            for (open in drafts.windows.toList()) open.settle(sent)
        }
    }

    /** Catches up with the answer to a request, which may have left from an earlier window. */
    private fun settle(sent: Sent) {
        if (!window.isShowing || activity.isGone) return
        submit.isEnabled = true
        if (sent != Sent.Accepted) return
        if (drafts.list.isEmpty()) window.close(activity) else draw()
    }
}
