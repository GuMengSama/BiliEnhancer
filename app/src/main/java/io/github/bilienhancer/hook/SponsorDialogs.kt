package io.github.bilienhancer.hook

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.bilienhancer.core.IdChangeCheck
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.NewSegment
import io.github.bilienhancer.core.RawSegment
import io.github.bilienhancer.core.SegmentDraft
import io.github.bilienhancer.core.Spacing
import io.github.bilienhancer.core.SponsorApi
import io.github.bilienhancer.core.SponsorBlock
import io.github.bilienhancer.core.SponsorContributor
import io.github.bilienhancer.core.SponsorSkip
import io.github.bilienhancer.core.UserIdCheck
import io.github.bilienhancer.core.VideoPage
import io.github.bilienhancer.core.VoteType
import io.github.bilienhancer.core.Write
import io.github.bilienhancer.core.WriteResult
import io.github.bilienhancer.core.sponsorAccountSetting
import io.github.bilienhancer.net.SponsorHttp
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Resolves and persists the SponsorBlock private user ID inside the Bilibili host process.
 *
 * - Keeps a pending id so a just-saved ID is not reverted by the pre-save remote snapshot, but drops it as soon as
 *   the remote value changes to a different non-empty id (a newer import wins immediately).
 * - Pushes a locally generated ID only when remote preferences are confirmed connected and empty, and only with
 *   [Write.Text.onlyIfUnset] so an id imported in the module app is preserved and returned.
 * - Caches the local SharedPreferences value in memory to avoid repeated main-thread disk reads.
 */
internal class SponsorUserIdStore(
    private val writer: ConfigWriter,
    private val log: Logger,
    private val remoteConnected: () -> Boolean = { true },
    private val readRemote: () -> String = { SponsorSkip.privateUserId },
) {
    private class Pending(val id: String, val baseline: String)

    @Volatile private var pending: Pending? = null
    @Volatile private var localCache: String? = null
    private val syncedLocalOnce = AtomicBoolean(false)

    fun resolve(context: Context): String {
        val remote = readRemote().trim()
        val held = pending
        if (held != null) {
            val caughtUp = remote == held.id
            val superseded = remote.isNotEmpty() && remote != held.baseline && remote != held.id
            if (!caughtUp && !superseded) return held.id
            if (pending === held) pending = null
        }
        if (remote.isNotEmpty()) {
            writeLocal(context, remote)
            return remote
        }
        val local = readLocal(context)
        if (local.isNotEmpty()) {
            if (remoteConnected() && syncedLocalOnce.compareAndSet(false, true)) {
                syncToModule(context, local)
            }
            return local
        }
        val generated = SponsorContributor.generateUserId()
        writeLocal(context, generated)
        if (remoteConnected() && syncedLocalOnce.compareAndSet(false, true)) {
            syncToModule(context, generated)
        }
        return generated
    }

    fun save(context: Context, newId: String, onDone: (Boolean, String?) -> Unit = { _, _ -> }) {
        val trimmed = newId.trim()
        val next = Pending(trimmed, readRemote().trim())
        pending = next
        writer.send(Write.Text(sponsorAccountSetting.key, trimmed)) { result ->
            if (result.saved) {
                writeLocal(context, trimmed)
            } else if (pending === next) {
                pending = null
                log.warn("sponsor: failed to sync private user id: ${redactUserText(result.reason, trimmed)}")
            }
            onDone(result.saved, result.reason)
        }
    }

    private fun readLocal(context: Context): String {
        localCache?.let { return it }
        val loaded = try {
            context.applicationContext
                .getSharedPreferences(LOCAL_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_PRIVATE_ID, null)
                ?.trim()
                .orEmpty()
        } catch (_: Throwable) {
            ""
        }
        localCache = loaded
        return loaded
    }

    private fun writeLocal(context: Context, id: String) {
        if (localCache == id) return
        localCache = id
        try {
            val prefs = context.applicationContext.getSharedPreferences(LOCAL_PREFS, Context.MODE_PRIVATE)
            if (prefs.getString(KEY_PRIVATE_ID, null) != id) {
                prefs.edit().putString(KEY_PRIVATE_ID, id).apply()
            }
        } catch (_: Throwable) {
        }
    }

    private fun syncToModule(context: Context, id: String) {
        writer.send(Write.Text(sponsorAccountSetting.key, id, onlyIfUnset = true)) { result ->
            if (result.saved) return@send
            val kept = result.kept?.trim().orEmpty()
            if (kept.isNotEmpty()) {
                if (kept != id) writeLocal(context, kept)
            } else {
                syncedLocalOnce.set(false)
            }
            log.info("sponsor: private id kept locally (${redactUserText(result.reason, id)})")
        }
    }

    private companion object {
        const val LOCAL_PREFS = "bilienhancer_sponsor"
        const val KEY_PRIVATE_ID = "private_user_id"
    }
}

/**
 * Framework-only SponsorBlock dialogs used inside the Bilibili host process:
 * - Segment list with upvote/downvote/undo/category-change
 * - Multi-segment submission dialog with page-bound live timestamp capture, validation, and duplicate check
 * - Contributor account dialog with stats, username update, and private ID backup/change
 */
internal object SponsorDialogs {
    private val io = Executors.newCachedThreadPool { task -> Thread(task, "BiliEnhancer-sb-ui").apply { isDaemon = true } }
    internal var testApi: SponsorApi? = null
    internal var bgExecutor: Executor = io
    private val drafts = object : LinkedHashMap<String, MutableList<SegmentDraft>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MutableList<SegmentDraft>>) = size > MAX_DRAFT_VIDEOS
    }
    private val inFlightSubmits = HashSet<String>()

    private fun onMain(block: () -> Unit) {
        Handler(Looper.getMainLooper()).post(block)
    }

    private fun vote(uuid: String, userId: String, type: VoteType?, category: String?): WriteResult =
        testApi?.vote(uuid, userId, type, category) ?: SponsorHttp.vote(uuid, userId, type, category)

    private fun submitSegments(bvid: String, cid: String, userId: String, durationSec: Double, segments: List<NewSegment>): WriteResult =
        testApi?.submitSegments(bvid, cid, userId, durationSec, segments)
            ?: SponsorHttp.submitSegments(bvid, cid, userId, durationSec, segments)

    private fun getUserInfo(publicUserId: String) =
        testApi?.getUserInfo(publicUserId) ?: SponsorHttp.getUserInfo(publicUserId)

    private fun setUsername(userId: String, username: String): WriteResult =
        testApi?.setUsername(userId, username) ?: SponsorHttp.setUsername(userId, username)

    private sealed interface ExistingState {
        data object Loading : ExistingState
        data class Loaded(val segments: List<RawSegment>) : ExistingState
        data class Failed(val message: String) : ExistingState
    }

    fun showSegmentList(
        activity: Activity,
        snapshot: PlaybackSnapshot?,
        skippedMs: Long,
        livePositionFor: (VideoPage) -> Long?,
        userIdStore: SponsorUserIdStore,
        onSubmitted: (PlaybackSnapshot) -> Unit,
        log: Logger,
        seekTo: (VideoPage, Long) -> Boolean,
        fetchSegments: (VideoPage) -> Result<List<RawSegment>>,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (snapshot == null) {
            toast(activity, "请先播放视频，再打开空降助手")
            return
        }
        val bvid = snapshot.bvid
        val userId = userIdStore.resolve(activity)
        val dark = isNightMode(activity)
        val existing = AtomicReference<ExistingState>(ExistingState.Loading)

        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, Spacing.SURFACE), dp(activity, Spacing.RELATED), dp(activity, Spacing.SURFACE), dp(activity, Spacing.PART))
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("空降助手 · $bvid")
            .setView(ScrollView(activity).apply { addView(list) })
            .setNegativeButton("关闭", null)
            .setNeutralButton("贡献者账号") { _, _ ->
                showAccount(activity, userIdStore, log)
            }
            .setPositiveButton("提交片段") { _, _ ->
                showSubmit(activity, snapshot, livePositionFor, userIdStore, onSubmitted, log, existing, seekTo)
            }
            .create()

        fun render(state: ExistingState) {
            list.removeAllViews()
            if (skippedMs > 0) list.addView(note(activity, "本机累计跳过视频时长 ${SponsorContributor.formatTime(skippedMs)}"))
            if (SponsorContributor.checkUserId(userId) == UserIdCheck.BELOW_SERVER_MINIMUM) {
                list.addView(note(activity, "你的私人 ID 少于 ${SponsorContributor.SERVER_MIN_USER_ID_LENGTH} 位：服务器会忽略投票、拒绝提交。"))
            }
            when (state) {
                ExistingState.Loading -> list.addView(note(activity, "正在获取片段…"))
                is ExistingState.Failed -> list.addView(note(activity, "获取失败：${state.message}"))
                is ExistingState.Loaded -> {
                    if (state.segments.isEmpty()) {
                        list.addView(note(activity, "这个视频（当前分 P）还没有片段。"))
                    }
                    state.segments.forEach { segment ->
                        list.addView(segmentRow(activity, segment, snapshot.durationMs, userId, dark, log) { positionMs ->
                            if (seekTo(snapshot.page, positionMs)) {
                                safeDismiss(activity, dialog)
                            } else {
                                toast(activity, "无法跳转，请确认当前分 P 和视频时长")
                            }
                        })
                    }
                }
            }
        }

        render(ExistingState.Loading)
        dialog.show()
        bgExecutor.execute {
            val result = fetchSegments(snapshot.page)
            val loaded: ExistingState = result.fold(
                onSuccess = { ExistingState.Loaded(it) },
                onFailure = { ExistingState.Failed(redactUserText(it.message, userId).ifBlank { it.javaClass.simpleName }) },
            )
            existing.set(loaded)
            onMain {
                if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@onMain
                render(loaded)
            }
        }
    }

    private fun segmentRow(
        activity: Activity,
        segment: RawSegment,
        durationMs: Long,
        userId: String,
        dark: Boolean,
        log: Logger,
        onSeek: (Long) -> Unit,
    ) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(activity, Spacing.RELATED), 0, dp(activity, Spacing.RELATED))
        val spec = SponsorContributor.categoryOf(segment.category)
        addView(
            TextView(activity).apply {
                text = buildString {
                    append(spec?.label ?: segment.category)
                    append(" · ").append(SponsorContributor.actionLabel(segment.actionType, segment.category))
                    if (segment.locked == 1) append(" · 已锁定")
                }
                setTypeface(typeface, Typeface.BOLD)
                spec?.let { setTextColor(if (dark) it.brightColor else it.color) }
            },
        )
        val matches = SponsorBlock.matchesDuration((segment.videoDurationSec * 1000).toInt(), durationMs.toInt())
        val startMs = if (segment.actionType == SponsorBlock.ACTION_FULL || !matches) null else seekPositionMs(segment.startSec)
        val timeRange = segmentTimeRange(segment)
        if (startMs != null) {
            addView(smallButton(activity, "$timeRange · 跳到起点") { onSeek(startMs) })
        }
        addView(note(activity, if (startMs != null) "票数 ${segment.votes}" else "$timeRange · 票数 ${segment.votes}"))
        addView(
            LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.START
                addView(actionButton(activity, "👍") { sendVote(activity, segment, userId, VoteType.UPVOTE, null, log) })
                addView(actionButton(activity, "👎") { sendVote(activity, segment, userId, VoteType.DOWNVOTE, null, log) })
                addView(actionButton(activity, "撤销投票") { sendVote(activity, segment, userId, VoteType.UNDO, null, log) })
                if (SponsorContributor.changeableCategories(segment.category, segment.actionType).isNotEmpty()) {
                    addView(actionButton(activity, "改分类") { chooseNewCategory(activity, segment, userId, log) })
                }
            },
        )
    }

    private fun chooseNewCategory(
        activity: Activity,
        segment: RawSegment,
        userId: String,
        log: Logger,
    ) {
        val candidates = SponsorContributor.changeableCategories(segment.category, segment.actionType)
        if (candidates.isEmpty()) {
            toast(activity, "没有可改成的分类")
            return
        }
        AlertDialog.Builder(activity)
            .setTitle("改为哪个分类？")
            .setItems(candidates.map { it.label }.toTypedArray()) { _, which ->
                sendVote(activity, segment, userId, null, candidates[which].key, log)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun sendVote(
        activity: Activity,
        segment: RawSegment,
        userId: String,
        type: VoteType?,
        category: String?,
        log: Logger,
    ) {
        if (segment.uuid.isBlank()) return
        if (SponsorContributor.checkUserId(userId) == UserIdCheck.BELOW_SERVER_MINIMUM) {
            toast(activity, "私人 ID 过短，服务器不会计入这次投票", long = true)
            return
        }
        val appContext = activity.applicationContext
        bgExecutor.execute {
            val result = runCatching { vote(segment.uuid, userId, type, category) }
                .getOrElse { WriteResult(false, null, redactUserText(it.message, userId).ifBlank { it.javaClass.simpleName }) }
            val detail = redactUserText(result.message, userId)
            log.info("sponsor: vote ${segment.uuid} type=$type category=$category -> ${result.httpCode} $detail")
            onMain {
                val message = when {
                    result.success -> detail
                    result.httpCode == 405 -> "已经投过票了"
                    else -> "失败（${result.httpCode ?: "网络错误"}）：$detail"
                }
                val duration = if (result.success && type != VoteType.UNDO && category == null) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
                Toast.makeText(appContext, message, duration).show()
            }
        }
    }

    private fun showSubmit(
        activity: Activity,
        snapshot: PlaybackSnapshot,
        livePositionFor: (VideoPage) -> Long?,
        userIdStore: SponsorUserIdStore,
        onSubmitted: (PlaybackSnapshot) -> Unit,
        log: Logger,
        existing: AtomicReference<ExistingState>,
        seekTo: (VideoPage, Long) -> Boolean,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val bvid = snapshot.bvid
        val cid = snapshot.page.cid.toString()
        val key = "$bvid:$cid"
        val durationSec = snapshot.durationMs.takeIf { it > 0L }?.div(1000.0)
        val userId = userIdStore.resolve(activity)
        val videoDrafts = synchronized(drafts) {
            drafts.getOrPut(key) { mutableListOf() }.also {
                if (it.isEmpty()) it += newDraft(snapshot.positionMs)
            }
        }

        val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: AlertDialog
        fun rebuild() {
            rows.removeAllViews()
            videoDrafts.forEachIndexed { index, draft ->
                rows.addView(
                    draftRow(
                        activity = activity,
                        index = index,
                        draft = draft,
                        currentPositionMs = { livePositionFor(snapshot.page) },
                        onPreview = {
                            val positionMs = SponsorContributor.parseTime(draft.start)?.let(::seekPositionMs)
                            when {
                                positionMs == null -> toast(activity, "请输入有效的时间")
                                seekTo(snapshot.page, positionMs) -> {
                                    safeDismiss(activity, dialog)
                                    toast(activity, "草稿已保留，可重新打开提交窗口继续编辑")
                                }
                                else -> toast(activity, "无法预览，请确认当前分 P 和视频时长")
                            }
                        },
                        onChanged = ::rebuild,
                        onRemove = {
                            videoDrafts.remove(draft)
                            rebuild()
                        },
                    ),
                )
            }
        }
        rebuild()

        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, Spacing.SURFACE), dp(activity, Spacing.RELATED), dp(activity, Spacing.SURFACE), dp(activity, Spacing.PART))
            addView(
                TextView(activity).apply {
                    text = buildString {
                        append(bvid).append(" · cid ").append(cid)
                        if (durationSec != null) append(" · 时长 ").append(SponsorContributor.formatTime(snapshot.durationMs))
                    }
                    textSize = 13f
                },
            )
            if (SponsorContributor.checkUserId(userId) == UserIdCheck.BELOW_SERVER_MINIMUM) {
                addView(note(activity, "你的私人 ID 少于 ${SponsorContributor.SERVER_MIN_USER_ID_LENGTH} 位，默认配置的服务器会拒绝提交。"))
            }
            addView(rows)
            addView(
                Button(activity).apply {
                    text = "＋ 添加片段"
                    isAllCaps = false
                    setOnClickListener {
                        videoDrafts += newDraft(livePositionFor(snapshot.page) ?: snapshot.positionMs)
                        rebuild()
                    }
                },
            )
            addView(note(activity, "提交后公开收录。时间格式：1:23.5 或秒数"))
        }

        dialog = AlertDialog.Builder(activity)
            .setTitle("提交空降片段")
            .setView(ScrollView(activity).apply { addView(content) })
            .setNegativeButton("关闭", null)
            .setPositiveButton("提交", null)
            .create()

        dialog.setOnDismissListener {
            synchronized(drafts) {
                if (videoDrafts.isEmpty()) drafts.remove(key)
            }
        }

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { button ->
                val validation = SponsorContributor.validateSubmission(videoDrafts, durationSec)
                if (validation.error != null) {
                    toast(activity, validation.error, long = true)
                    return@setOnClickListener
                }
                val candidates = validation.segments
                val warnings = buildList {
                    if (SponsorContributor.checkUserId(userId) == UserIdCheck.BELOW_SERVER_MINIMUM) {
                        add("私人 ID 少于 ${SponsorContributor.SERVER_MIN_USER_ID_LENGTH} 位，服务器很可能拒绝。")
                    }
                    when (val state: ExistingState = existing.get() ?: ExistingState.Loading) {
                        ExistingState.Loading -> add("已有片段还在加载，暂时无法检查是否与别人的提交重复。")
                        is ExistingState.Failed -> add("已有片段加载失败（${state.message}），暂时无法检查是否重复。")
                        is ExistingState.Loaded -> SponsorContributor.findDuplicateWarning(candidates, state.segments)?.let(::add)
                    }
                }
                val send = {
                    val started = synchronized(inFlightSubmits) { inFlightSubmits.add(key) }
                    if (!started) {
                        toast(activity, "这个视频正在提交，请稍候")
                    } else {
                        button.isEnabled = false
                        val submittedDrafts = videoDrafts.toList()
                        submitAsync(activity, snapshot, durationSec ?: 0.0, userId, candidates, log) { ok ->
                            synchronized(inFlightSubmits) { inFlightSubmits.remove(key) }
                            if (ok) {
                                synchronized(drafts) {
                                    videoDrafts.removeAll { draft -> submittedDrafts.any { it === draft } }
                                    if (videoDrafts.isEmpty()) drafts.remove(key)
                                }
                                onSubmitted(snapshot)
                                safeDismiss(activity, dialog)
                            } else if (!activity.isFinishing && !activity.isDestroyed && dialog.isShowing) {
                                button.isEnabled = true
                            }
                        }
                    }
                }
                if (warnings.isEmpty()) {
                    send()
                } else {
                    AlertDialog.Builder(activity)
                        .setTitle("确认提交？")
                        .setMessage(warnings.joinToString("\n\n"))
                        .setNegativeButton("取消", null)
                        .setPositiveButton("仍要提交") { _, _ -> send() }
                        .show()
                }
            }
        }
        dialog.show()
    }

    private fun submitAsync(
        activity: Activity,
        snapshot: PlaybackSnapshot,
        durationSec: Double,
        userId: String,
        segments: List<NewSegment>,
        log: Logger,
        onDone: (Boolean) -> Unit,
    ) {
        val appContext = activity.applicationContext
        bgExecutor.execute {
            val result = runCatching {
                submitSegments(snapshot.bvid, snapshot.page.cid.toString(), userId, durationSec, segments)
            }.getOrElse {
                val detail = redactUserText(it.message, userId).ifBlank { it.javaClass.simpleName }
                log.warn("sponsor: submit failed: $detail")
                WriteResult(false, null, detail)
            }
            val detail = redactUserText(result.message, userId)
            log.info("sponsor: submit ${snapshot.bvid} cid=${snapshot.page.cid} n=${segments.size} -> ${result.httpCode} $detail")
            onMain {
                val message = if (result.success) {
                    "提交成功，感谢贡献！"
                } else {
                    "提交失败（${result.httpCode ?: "网络错误"}）：$detail"
                }
                Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
                onDone(result.success)
            }
        }
    }

    private fun newDraft(positionMs: Long): SegmentDraft {
        val category = SponsorContributor.submittableCategories.first()
        val time = SponsorContributor.formatTime(positionMs)
        return SegmentDraft(category, category.submittableActions.first(), time, time)
    }

    private fun draftRow(
        activity: Activity,
        index: Int,
        draft: SegmentDraft,
        currentPositionMs: () -> Long?,
        onPreview: () -> Unit,
        onChanged: () -> Unit,
        onRemove: () -> Unit,
    ) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(activity, Spacing.PART), 0, 0)
        addView(
            LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    TextView(activity).apply {
                        text = "片段 ${index + 1}"
                        setTypeface(typeface, Typeface.BOLD)
                    },
                    LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
                )
                addView(smallButton(activity, "删除", onRemove))
            },
        )
        addView(
            smallButton(activity, "分类：${draft.category.label}") {
                val categories = SponsorContributor.submittableCategories
                AlertDialog.Builder(activity)
                    .setTitle("选择分类")
                    .setItems(categories.map { it.label }.toTypedArray()) { _, which ->
                        draft.category = categories[which]
                        val allowed = draft.category.submittableActions
                        if (draft.action !in allowed) draft.action = allowed.first()
                        onChanged()
                    }
                    .show()
            },
        )
        val actions = draft.category.submittableActions
        if (actions.size > 1) {
            addView(
                smallButton(activity, "动作：${SponsorContributor.actionLabel(draft.action, draft.category.key)}") {
                    draft.action = actions[(actions.indexOf(draft.action) + 1) % actions.size]
                    onChanged()
                },
            )
        }
        when (draft.action) {
            SponsorBlock.ACTION_FULL -> addView(note(activity, "整段视频属于此分类，无需时间"))
            SponsorBlock.ACTION_POI -> addView(timeRow(activity, "时间点", draft.start, currentPositionMs) { draft.start = it })
            else -> {
                addView(timeRow(activity, "开始", draft.start, currentPositionMs) { draft.start = it })
                addView(timeRow(activity, "结束", draft.end, currentPositionMs) { draft.end = it })
            }
        }
        if (draft.action != SponsorBlock.ACTION_FULL) {
            addView(smallButton(activity, "跳到起点预览", onPreview))
        }
    }

    private fun timeRow(
        context: Context,
        label: String,
        initial: String,
        currentPositionMs: () -> Long?,
        onChange: (String) -> Unit,
    ) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val input = EditText(context).apply {
            setText(initial)
            inputType = InputType.TYPE_CLASS_TEXT
            isSingleLine = true
            addTextChangedListener(
                object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) = onChange(s?.toString().orEmpty())
                },
            )
        }
        addView(TextView(context).apply { text = label }, LinearLayout.LayoutParams(dp(context, 52), WRAP_CONTENT))
        addView(input, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(
            smallButton(context, "设为当前") {
                val pos = currentPositionMs()
                if (pos == null) {
                    toast(context, "当前播放已切换，请重新打开提交窗口")
                } else {
                    input.setText(SponsorContributor.formatTime(pos))
                }
            },
        )
    }

    fun showAccount(
        activity: Activity,
        userIdStore: SponsorUserIdStore,
        log: Logger,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val privateId = userIdStore.resolve(activity)
        val status = TextView(activity).apply {
            text = "正在获取贡献统计…"
            textSize = 14f
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, Spacing.SURFACE), dp(activity, Spacing.RELATED), dp(activity, Spacing.SURFACE), dp(activity, Spacing.PART))
            addView(status)
            if (SponsorContributor.checkUserId(privateId) == UserIdCheck.BELOW_SERVER_MINIMUM) {
                addView(
                    TextView(activity).apply {
                        text = SponsorContributor.SHORT_ID_WARNING
                        textSize = 13f
                        setPadding(0, dp(activity, Spacing.RELATED), 0, 0)
                    },
                )
            }
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("贡献者账号")
            .setView(ScrollView(activity).apply { addView(content) })
            .setItems(arrayOf("复制公开 ID", "设置用户名", "查看 / 备份私人 ID", "更换私人 ID")) { _, which ->
                when (which) {
                    0 -> {
                        val appContext = activity.applicationContext
                        bgExecutor.execute {
                            val publicId = SponsorContributor.publicUserId(privateId)
                            onMain { copyText(appContext, publicId, "已复制公开 ID", sensitive = false) }
                        }
                    }
                    1 -> promptUsername(activity, privateId, log)
                    2 -> showPrivateId(activity, privateId)
                    3 -> promptChangePrivateId(activity, privateId, userIdStore)
                }
            }
            .setNegativeButton("取消", null)
            .create()
        dialog.show()

        bgExecutor.execute {
            val publicId = SponsorContributor.publicUserId(privateId)
            val info = getUserInfo(publicId)
            onMain {
                if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@onMain
                status.text = info.fold(
                    onSuccess = { user -> "${SponsorContributor.formatUserInfo(user)}\n\n公开 ID：$publicId" },
                    onFailure = { "获取失败：${redactUserText(it.message, privateId).ifBlank { it.javaClass.simpleName }}" },
                )
            }
        }
    }

    private fun promptUsername(activity: Activity, privateId: String, log: Logger) {
        val input = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT
            isSingleLine = true
            hint = "1–64 个字符"
        }
        val container = LinearLayout(activity).apply {
            setPadding(dp(activity, Spacing.SURFACE), dp(activity, Spacing.RELATED), dp(activity, Spacing.SURFACE), dp(activity, Spacing.PART))
            addView(input, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("设置用户名")
            .setView(container)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { button ->
                val name = input.text.toString().trim()
                when {
                    name.isEmpty() || name.length > 64 -> toast(activity, "用户名需为 1–64 个字符", long = true)
                    name == privateId -> toast(activity, "用户名不能与私人 ID 相同", long = true)
                    else -> {
                        button.isEnabled = false
                        val appContext = activity.applicationContext
                        bgExecutor.execute {
                            val result = runCatching { setUsername(privateId, name) }
                                .getOrElse { WriteResult(false, null, redactUserText(it.message, privateId).ifBlank { it.javaClass.simpleName }) }
                            val detail = redactUserText(result.message, privateId)
                            log.info("sponsor: setUsername -> ${result.httpCode} $detail")
                            onMain {
                                val msg = if (result.success) "用户名已更新" else "失败（${result.httpCode ?: "—"}）：$detail"
                                Toast.makeText(appContext, msg, Toast.LENGTH_LONG).show()
                                if (result.success) {
                                    safeDismiss(activity, dialog)
                                } else if (!activity.isFinishing && !activity.isDestroyed && dialog.isShowing) {
                                    button.isEnabled = true
                                }
                            }
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    private fun showPrivateId(activity: Activity, privateId: String) {
        AlertDialog.Builder(activity)
            .setTitle("查看 / 备份私人 ID")
            .setMessage("私人 ID 相当于密码，别人拿到就能冒充你提交和投票，请勿分享。\n\n$privateId")
            .setNegativeButton("取消", null)
            .setPositiveButton("复制") { _, _ ->
                copyText(activity.applicationContext, privateId, "已复制私人 ID，请妥善保存", sensitive = true)
            }
            .show()
    }

    private fun promptChangePrivateId(activity: Activity, currentId: String, userIdStore: SponsorUserIdStore) {
        val input = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            isSingleLine = true
            hint = "粘贴其他平台的私人 ID"
        }
        val container = LinearLayout(activity).apply {
            setPadding(dp(activity, Spacing.SURFACE), dp(activity, Spacing.RELATED), dp(activity, Spacing.SURFACE), dp(activity, Spacing.PART))
            addView(input, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("更换私人 ID")
            .setMessage("可沿用浏览器插件等其他平台的私人 ID，让贡献合并到同一账号。至少 ${SponsorContributor.MIN_USER_ID_LENGTH} 个字符，不能包含空格。")
            .setView(container)
            .setNegativeButton("取消", null)
            .setNeutralButton("随机生成") { _, _ ->
                confirmChangePrivateId(activity, currentId, SponsorContributor.generateUserId(), null, userIdStore)
            }
            .setPositiveButton("保存", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                when (val check = SponsorContributor.checkNewUserId(currentId, input.text.toString())) {
                    IdChangeCheck.Unchanged -> safeDismiss(activity, dialog)
                    is IdChangeCheck.Rejected -> toast(activity, check.message, long = true)
                    is IdChangeCheck.Ready -> {
                        safeDismiss(activity, dialog)
                        confirmChangePrivateId(activity, currentId, check.newId, check.warning, userIdStore)
                    }
                }
            }
        }
        dialog.show()
    }

    private fun confirmChangePrivateId(
        activity: Activity,
        currentId: String,
        newId: String,
        extraWarning: String?,
        userIdStore: SponsorUserIdStore,
    ) {
        if (newId == currentId) return
        val message = buildString {
            append("更换后，之前的提交与投票将不再属于这个设备，除非你保留旧 ID 并在以后换回。请先备份旧 ID。")
            if (extraWarning != null) append("\n\n").append(extraWarning)
        }
        val appContext = activity.applicationContext
        val dialog = AlertDialog.Builder(activity)
            .setTitle("更换私人 ID")
            .setMessage(message)
            .setNegativeButton("取消", null)
            .setNeutralButton("复制旧 ID", null)
            .setPositiveButton("确认更换") { _, _ ->
                userIdStore.save(appContext, newId) { saved, reason ->
                    val text = if (saved) "私人 ID 已更换" else "保存失败：${redactUserText(reason, newId).ifBlank { "未知原因" }}"
                    Toast.makeText(appContext, text, Toast.LENGTH_LONG).show()
                }
            }
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                copyText(appContext, currentId, "已复制私人 ID，请妥善保存", sensitive = true)
            }
        }
        dialog.show()
    }

    private fun safeDismiss(activity: Activity, dialog: AlertDialog) {
        if (!activity.isFinishing && !activity.isDestroyed && dialog.isShowing) {
            try {
                dialog.dismiss()
            } catch (_: Throwable) {
            }
        }
    }

    private fun isNightMode(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun seekPositionMs(seconds: Double): Long? {
        val milliseconds = seconds * 1000
        return milliseconds.takeIf { it >= 0 && it < Long.MAX_VALUE.toDouble() }?.let { Math.round(it) }
    }

    private fun segmentTimeRange(segment: RawSegment): String {
        if (segment.actionType == SponsorBlock.ACTION_FULL) return "整个视频"
        val startMs = seekPositionMs(segment.startSec) ?: return "时间无效"
        val start = SponsorContributor.formatTime(startMs)
        if (segment.actionType == SponsorBlock.ACTION_POI) return start
        val endMs = seekPositionMs(segment.endSec) ?: return start
        return "$start – ${SponsorContributor.formatTime(endMs)}"
    }

    private fun actionButton(context: Context, label: String, onClick: () -> Unit) = Button(context).apply {
        text = label
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        setOnClickListener { onClick() }
    }

    private fun smallButton(context: Context, label: String, onClick: () -> Unit) = Button(context).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun note(context: Context, text: String) = TextView(context).apply {
        this.text = text
        textSize = 12f
        setPadding(0, dp(context, Spacing.RELATED), 0, dp(context, Spacing.TIGHT))
    }

    private fun copyText(context: Context, text: String, toastMessage: String, sensitive: Boolean) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("BiliEnhancer", text)
        if (sensitive) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(EXTRA_IS_SENSITIVE, true)
            }
        }
        clipboard.setPrimaryClip(clip)
        toast(context, toastMessage)
    }

    private fun toast(context: Context, message: String, long: Boolean = false) {
        Toast.makeText(context, message, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()

    private const val MAX_DRAFT_VIDEOS = 16
    private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
}

private fun redactUserText(message: String?, userId: String = ""): String {
    val raw = message?.takeIf { it.isNotBlank() } ?: return ""
    var out = SponsorApi.redactCredentials(raw)
    if (userId.isNotEmpty() && userId in out) out = out.replace(userId, "***")
    return out
}
