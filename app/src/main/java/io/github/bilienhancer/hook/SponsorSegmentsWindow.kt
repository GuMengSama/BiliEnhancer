package io.github.bilienhancer.hook

import android.app.Activity
import android.app.AlertDialog
import android.widget.LinearLayout
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.MarkKind
import io.github.bilienhancer.core.PrivateId
import io.github.bilienhancer.core.RawSegment
import io.github.bilienhancer.core.Sent
import io.github.bilienhancer.core.Spacing
import io.github.bilienhancer.core.SponsorBlock
import io.github.bilienhancer.core.Timecode
import io.github.bilienhancer.core.Vote
import io.github.bilienhancer.core.span
import io.github.bilienhancer.core.startMs
import io.github.bilienhancer.net.SponsorHttp

/** Lists what people marked in [page], and lets the contributor have a say in each mark. The other sponsor windows open from here. */
internal class SegmentsWindow(
    private val activity: Activity,
    private val page: ReviewedPage,
    private val skippedMs: Long,
    private val ids: SponsorUserIdStore,
    private val log: Logger,
) {
    /** Null until they are here. */
    private var marks: Result<List<RawSegment>>? = null
    private lateinit var body: LinearLayout
    private val me get() = ids.resolve(activity)
    private val window: AlertDialog = AlertDialog.Builder(activity)
        .setTitle("空降助手")
        .setView(activity.dialogPage { body = this })
        .setNegativeButton("关闭", null)
        .setNeutralButton("我的账号") { _, _ -> AccountWindow(activity, ids, log).show() }
        .setPositiveButton("标记片段") { _, _ -> SubmitWindow(activity, page, ids, log) { marks }.show() }
        .create()

    fun show() {
        if (activity.isGone) return
        draw()
        window.show()
        Background.run(page.segments) {
            marks = it
            if (window.isShowing && !activity.isGone) draw()
        }
    }

    private fun draw() = with(body) {
        removeAllViews()
        words("${page.start.bvid} 的当前分 P", size = 12f)
        if (skippedMs > 0) words("这台手机一共替你跳过了 ${Timecode.clock(skippedMs / 1000)}", size = 12f, above = 0)
        if (PrivateId.isWeak(me)) words(PrivateId.WEAK_NOTE, size = 12f)
        when (val found = marks) {
            null -> words("正在查找片段…")
            else -> found.fold(
                { all -> if (all.isEmpty()) words("还没有人标记过片段，你可以来标第一个") else all.forEach(::drawMark) },
                { words("没有查到片段：${it.message ?: it.javaClass.simpleName}") },
            )
        }
    }

    private fun drawMark(mark: RawSegment) = with(body) {
        val kind = MarkKind.of(mark.category)
        val name = listOf(kind?.label ?: mark.category, MarkKind.actionLabel(mark.actionType, mark.category)).joinToString(" · ")
        val title = words(name, size = 15f, bold = true, above = Spacing.PART)
        kind?.let { title.setTextColor(it.ink(activity.isNight)) }

        // A mark made for another cut of the video points at the wrong moments of this one.
        val fits = SponsorBlock.matchesDuration((mark.videoDurationSec * 1000).toInt(), page.start.durationMs.toInt())
        if (mark.actionType != SponsorBlock.ACTION_FULL) {
            if (fits) push("${mark.span()}，跳过去看看") { visit(mark) } else words(mark.span(), above = 0)
        }
        words("${mark.votes} 票" + if (mark.locked == 1) "，已锁定" else "", size = 12f, above = 0)
        line {
            for ((label, vote) in VOTES) push(label, narrow = true) { cast(vote, mark) }
            val others = MarkKind.insteadOf(mark)
            if (others.isNotEmpty()) push("改分类", narrow = true) { move(mark, others) }
        }
    }

    private fun visit(mark: RawSegment) =
        if (page.seek(mark.startMs)) window.close(activity) else activity.toast("跳不过去，播放的可能已经不是这个视频")

    private fun move(mark: RawSegment, others: List<MarkKind>) {
        AlertDialog.Builder(activity)
            .setTitle("它应该是")
            .setItems(others.map { it.label }.toTypedArray()) { _, at -> cast(Vote.Move(others[at].key), mark) }
            .show()
    }

    private fun cast(vote: Vote, mark: RawSegment) {
        val voter = me
        when {
            mark.uuid.isBlank() -> return
            PrivateId.isWeak(voter) -> return activity.toast("没有投出去。私人 ID 太短，服务器不会算你的票", long = true)
            !voting.add(mark.uuid) -> return activity.toast("上一票还没发完，等一下")
        }
        val app = activity.applicationContext
        Background.run({ SponsorHttp.api.vote(mark.uuid, vote, voter) }) { sent ->
            voting -= mark.uuid
            log.info("sponsor: vote $vote ${sent.outcome}")
            app.toast(answerTo(vote, mark, sent), long = true)
        }
    }

    /** The servers accept more than they count, so none of this promises an effect. */
    private fun answerTo(vote: Vote, mark: RawSegment, sent: Sent): String = when {
        sent is Sent.Refused && sent.code == 405 -> "这一票你投过了"
        sent != Sent.Accepted -> sent.problem.orEmpty()
        mark.locked == 1 && vote != Vote.Up -> "已发出，不过片段已锁定，普通账号改不动它"
        vote == Vote.Undo -> "已发出，你的票会撤回"
        vote is Vote.Move -> "已发出，改不改要看其他人的票"
        else -> "已发出，新账号的票服务器可能不计"
    }

    private companion object {
        /** The marks with a vote on its way, which a new window has to know too. Only for the main thread. */
        val voting = HashSet<String>()
        val VOTES = listOf("👍" to Vote.Up, "👎" to Vote.Down, "撤销投票" to Vote.Undo)
    }
}
