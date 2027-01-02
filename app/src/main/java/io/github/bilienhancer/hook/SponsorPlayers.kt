package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.Toast
import io.github.bilienhancer.core.BarTrack
import io.github.bilienhancer.core.Bvid
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.FullLabel
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.Marks
import io.github.bilienhancer.core.Players
import io.github.bilienhancer.core.RawSegment
import io.github.bilienhancer.core.Segment
import io.github.bilienhancer.core.SegmentCategory
import io.github.bilienhancer.core.SegmentMode
import io.github.bilienhancer.core.Skipper
import io.github.bilienhancer.core.SponsorBlock
import io.github.bilienhancer.core.SponsorPlayback
import io.github.bilienhancer.core.SponsorSkip
import io.github.bilienhancer.core.Step
import io.github.bilienhancer.core.Thrown
import io.github.bilienhancer.core.Timecode
import io.github.bilienhancer.core.Trail
import io.github.bilienhancer.core.VideoPage
import io.github.bilienhancer.net.SponsorHttp
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Snapshot of the currently playing video page, used by segment list and submission dialogs. */
internal data class PlaybackSnapshot(
    val page: VideoPage,
    val bvid: String,
    val positionMs: Long,
    val durationMs: Long,
)

/** The page that a contributor window is about: [start] is how it played when the window opened, the rest asks the player now. */
internal class ReviewedPage(
    val start: PlaybackSnapshot,
    /** Null once the player went on to another page. */
    val position: () -> Long?,
    /** Whether the player could go there. */
    val seek: (ms: Long) -> Boolean,
    /** Blocks. */
    val segments: () -> Result<List<RawSegment>>,
    /** Has the marks of this page looked up again, after new ones were sent in. */
    val refresh: () -> Unit,
)

/**
 * Colors the community-marked segments and highlights of the video a player plays on its progress bars, skips
 * auto-skip segments, prompts for manual-skip segments and POI highlights, reports skipped views when enabled,
 * and exposes activity-scoped playback snapshots for contributor dialogs.
 */
class SponsorPlayers(
    private val classLoader: ClassLoader,
    private val log: Logger,
    private val live: () -> Boolean,
    private val fail: (Throwable) -> Unit,
    private val skipped: (Long) -> Unit,
    download: (bvid: String, page: VideoPage, operation: Int) -> String = { bvid, page, operation -> SponsorFetch.get(bvid, page, log, operation) },
) : Players {
    internal val titleBadge = SponsorTitleBadge()
    private val api by lazy { PlayerApi(classLoader) }
    private val sessions = WeakHashMap<Any, Session>()
    private val main = Handler(Looper.getMainLooper())
    private val lookups = SponsorLookups(
        Executors.newFixedThreadPool(2) { task -> Thread(task, "BiliEnhancer-sponsor").apply { isDaemon = true } },
        SystemClock::elapsedRealtime,
        download,
    )

    // Bounded pool + bounded queue so a dead primary server can never pile up unbounded report threads.
    private val reporter by lazy {
        ThreadPoolExecutor(
            0,
            2,
            30L,
            TimeUnit.SECONDS,
            ArrayBlockingQueue(32),
            { task -> Thread(task, "BiliEnhancer-sponsor-io").apply { isDaemon = true } },
            ThreadPoolExecutor.DiscardOldestPolicy(),
        )
    }
    @Volatile private var fetchErrorLogged = false

    private val newPlayers = NewPageReader(log)
    private val newWindows = NewPageReader(log, "small window")
    private val oldWindows = NewPageReader(log, "small window")
    private var oldWindow: OldWindow? = null
    private val storyBars = NewPageReader(log, "vertical page")
    private var storyBar: StoryBar? = null
    private val newBars = NewPageReader(log)
    private val newWindowBars = NewPageReader(log, "small window")
    private var newWindowBar: NewWindowBar? = null
    private val composeCanvas by lazy { ComposeCanvas(classLoader) }
    private val marks by lazy { MarkPainter(Resources.getSystem().displayMetrics.density) }
    private val drawnTrack = RectF()
    private val newTitle = NewPageTitle(NewPageReader(log)) { activity ->
        sessions.values.any { it.labelled && it.isOpen && it.hasActivity(activity) }
    }

    override fun seekBar(bar: Any, container: Any) {
        session(container).attach(bar as View, Track.SEEK_BAR)
    }

    override fun oldWindow(step: Any) {
        oldWindows.read {
            val window = oldWindow ?: OldWindow(classLoader, step.javaClass).also { oldWindow = it }
            val container = window.container(step) ?: return@read null
            val session = session(container) { WindowPlayer(OldPlayer(api, it), oldWindows) }
            val bar = window.bar(step)
            sessions.values.forEach { if (it !== session) it.detach(bar) }
            session.attach(bar, Track.LINE)
        }
    }

    override fun storyBar(bar: Any) {
        storyBars.read {
            val shape = storyBar ?: StoryBar(classLoader, bar.javaClass).also { storyBar = it }
            val session = session(shape.container(bar) ?: return@read null) { OldPlayer(api, it, VideoPlayer.STORY_CLEARANCE_DP) }
            sessions.values.forEach { if (it !== session) it.detach(bar as View) }
            session.moveTo(bar as View)
        }
    }

    override fun progress(step: Any, state: Any) {
        val (service, length) = newPlayers.read { NewPlayer.serviceOf(step) to NewPlayer.duration(state) } ?: return
        onMain {
            val session = sessions[service] ?: run {
                val player = newPlayers.read { NewPlayer(service, newPlayers) } ?: return@onMain
                sessions.values.removeAll { it.endIfClosed() }
                Session(player).also { sessions[service] = it }
            }
            session.progressed(length)
        }
    }

    /** Nothing in the window tells how the playback goes on, so it is asked while the window is open. */
    override fun window(session: Any) {
        main.post {
            guarded {
                if (session in sessions) return@guarded
                val player = newWindows.read { NewWindow(session, newWindows) } ?: return@guarded
                follow(player, Session(player).also { sessions[session] = it })
            }
        }
    }

    private fun follow(window: NewWindow, session: Session) {
        if (session.endIfClosed()) {
            sessions.values.remove(session)
            return
        }
        session.progressed(window.length())
        main.postDelayed({ guarded { follow(window, session) } }, WINDOW_STEP_MS)
    }

    override fun windowBar(modifier: Any): Any? = newWindowBars.read {
        val bar = newWindowBar ?: NewWindowBar(classLoader) { scope -> paint(newWindowBars, scope, null) { it.isOpenWindow } }.also { newWindowBar = it }
        bar.over(modifier)
    }

    override fun drawn(scope: Any, track: BarTrack?) = paint(newBars, scope, track) { it.isOpen }

    /** A page lower in the stack stands still, so the bar belongs to the player of [those] that moved last. */
    private fun paint(reader: NewPageReader, scope: Any, track: BarTrack?, those: (Session) -> Boolean) {
        if (!live()) return
        val shown = sessions.values.filter(those).maxByOrNull { it.movedAt }?.snapshot ?: return
        if (shown.isEmpty) return
        reader.read {
            if (track == null) {
                composeCanvas.size(scope).let { drawnTrack.set(0f, 0f, it.width, it.height) }
            } else {
                drawnTrack.set(track.left, track.top, track.left + track.width, track.top + track.height)
            }
            marks.paint(composeCanvas.of(scope), drawnTrack, shown)
        }
    }

    override fun titled(loader: ClassLoader, args: List<Any?>): List<Any?>? = newTitle.withBadge(loader, args)

    override fun functionWidget(widget: Any): Boolean {
        if (api.tag(widget) != LINE_TAG) return false
        val container = api.containerOf(widget) ?: return false
        session(container).attach(api.view(widget) as View, Track.LINE)
        return true
    }

    /** Returns the snapshot for the player attached to [activity], never picking another activity's stale video. */
    internal fun currentSnapshot(activity: Activity): PlaybackSnapshot? {
        val target = sessions.values.firstOrNull { it.hasActivity(activity) } ?: return null
        return target.currentSnapshot()
    }

    /** What plays in [activity], for the contributor windows. Null when nothing does. */
    internal fun review(activity: Activity): ReviewedPage? {
        val start = currentSnapshot(activity) ?: return null
        val page = start.page
        return ReviewedPage(
            start,
            position = { livePositionFor(activity, page) },
            seek = { seekTo(activity, page, it) },
            segments = { fetchSegments(page) },
            refresh = { refreshPage(page) },
        )
    }

    /** Returns the live playback position of [expectedPage] inside [activity], or null if the page changed. */
    internal fun livePositionFor(activity: Activity, expectedPage: VideoPage): Long? {
        val target = sessions.values.firstOrNull { it.hasActivity(activity) } ?: return null
        val snap = target.currentSnapshot() ?: return null
        return if (snap.page == expectedPage) snap.positionMs else null
    }

    internal fun fetchSegments(page: VideoPage): Result<List<RawSegment>> = runCatching {
        val request = lookups.acquire(page)
        try {
            request.result.get().raw
        } finally {
            request.release()
        }
    }

    internal fun seekTo(activity: Activity, page: VideoPage, position: Long): Boolean =
        runCatching {
            sessions.values.firstOrNull { it.hasActivity(activity) && it.currentSnapshot()?.page == page }
                ?.seekForReview(page, position) == true
        }.getOrDefault(false)

    /** Settings may change while the player is paused and no progress updates are arriving. */
    internal fun refreshTitleBadges() {
        main.post { sessions.values.forEach { it.updateTitleBadge() } }
    }

    /** Clears cached marks for [page] and triggers a fresh fetch from the primary server (called after submitting a new segment). */
    internal fun refreshPage(page: VideoPage) {
        main.post {
            SponsorFetch.usePrimary(Bvid.of(page.aid))
            lookups.invalidate(page)
            sessions.values.forEach { it.refetchIfShowing(page) }
        }
    }

    private fun session(container: Any, player: (Any) -> VideoPlayer = { OldPlayer(api, it) }): Session {
        val core = api.core(container)
        return sessions.getOrPut(core) {
            Session(player(container)).also { session ->
                api.observe(core) { position, length -> onMain { session.onTick(position, length) } }
                api.observeSeeks(core) { target -> onMain { session.sought(target) } }
            }
        }
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) guarded(block) else main.post { guarded(block) }
    }

    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            fail(t)
        }
    }

    private inner class Session(private val player: VideoPlayer) {
        private val bars = ArrayList<WeakReference<SegmentBar>>()
        private var page: VideoPage? = null
        private var skipper = Skipper(emptyList())
        private var skipperKey: Pair<List<Segment>, List<Segment>> = emptyList<Segment>() to emptyList()
        private var recheckPending = false
        private val prompt = SponsorManualPrompt()
        private var request: SponsorLookups.Lease? = null
        private var playback = SponsorPlayback()
        private val undoPrompt = SponsorManualPrompt()
        private var loaded = false
        private var firstStep = true
        private var reviewTarget: Int? = null
        var snapshot = BarSnapshot(emptyList(), emptyList(), 0)
            private set
        private var retryAt = 0L
        private var poiHandledPage: VideoPage? = null
        private var promptedSegment: Segment? = null
        private var lastPosition = 0
        private var stateGeneration = 0
        private var recheckAtPos = 0
        private var wasLive = false

        private var all = Marks.NONE
        private var modes: Any? = null

        private var duration = 0

        /** Ties what is noted to the lookup of this page. */
        private var operation = 0
        private var lookupFailed = false
        private var hiddenNotedFor: VideoPage? = null

        /** The marks as they were last noted, and how many of them are usable. */
        private var notedMarks: List<Int>? = null

        private fun note(code: EventCode, count: Int = 1) = Trail.note(Features.SPONSOR_SKIP, code, count, operation)

        /** Notes what the lookup of this page came to, again when a setting or the length changes it. */
        private fun noteState() {
            if (page == null || !loaded || duration <= 0) return
            val counts = listOf(all.segments.size + all.highlights.size, matching, skipperKey.first.size, skipperKey.second.size)
            if (counts == notedMarks) return
            if (counts[0] != notedMarks?.first()) if (counts[0] == 0) note(EventCode.SPONSOR_NO_SEGMENTS) else note(EventCode.SPONSOR_FOUND, counts[0])
            note(EventCode.SPONSOR_DURATION_MATCHED, counts[1])
            note(EventCode.SPONSOR_AUTO, counts[2])
            note(EventCode.SPONSOR_MANUAL, counts[3])
            notedMarks = counts
        }

        /** How many marks are for a video of this length. */
        private var matching = 0

        /** The buttons go with the window, but only once the views around it are no longer being taken apart. */
        private val closing = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit

            override fun onViewDetachedFromWindow(v: View) {
                main.post { guarded { removeButtons() } }
            }
        }

        private val recheck = Runnable {
            recheckPending = false
            guarded {
                if (!live()) return@guarded
                val before = page
                syncPage()
                if (page != before) return@guarded
                if (duration <= 0) return@guarded
                val nowPos = player.position() ?: return@guarded
                // Paused: the position did not move, so another Recheck would spin until the next real tick.
                if (nowPos == recheckAtPos) return@guarded
                handleStep(skipper.step(nowPos, playback.speed), nowPos)
            }
        }

        fun sought(target: Long) {
            if (target <= 0 && lastPosition <= 0) return
            playback.sought()
            cancelRecheck()
        }

        /** The new page's player went on. Its bar follows a dragging finger, so the position comes from the player. */
        fun progressed(length: Int) {
            val position = player.position() ?: return
            if (position != newestPosition) {
                newestPosition = position
                movedAt = SystemClock.elapsedRealtime()
            }
            onTick(position, length)
        }

        private var newestPosition = -1

        /** When the new page's player last changed its position. A paused one keeps going on without. */
        var movedAt = 0L
            private set

        /** Whether this is a player the new page still uses. */
        val isOpen: Boolean get() = player is NewPlayer && !player.isClosed

        /** Whether this is the new page's small window. */
        val isOpenWindow: Boolean get() = player is NewWindow && !player.isClosed

        /** The new page builds a player for every video. True when it is done with this one. */
        fun endIfClosed(): Boolean {
            if (!player.isClosed) return false
            resetPage(null, 0)
            return true
        }

        fun attach(view: View, track: Track) {
            bars.removeAll { it.get() == null }
            if (bars.any { it.get()?.view === view }) return
            val bar = SegmentBar(view, track, live, fail) { snapshot }
            bars.add(WeakReference(bar))
            if (live()) syncPage()
            bar.show()
            if (player.inWindow) view.addOnAttachStateChangeListener(closing)
        }

        /** The player goes on to the video of [view], a seek bar, and leaves the bars of the others. */
        fun moveTo(view: View) {
            bars.mapNotNull { it.get()?.view }.forEach { if (it !== view) detach(it) }
            attach(view, Track.SEEK_BAR)
        }

        /** [view] shows another player from now on. */
        fun detach(view: View) {
            val bar = bars.firstNotNullOfOrNull { ref -> ref.get()?.takeIf { it.view === view } } ?: return
            bars.removeAll { it.get() === bar }
            bar.hide()
            view.removeOnAttachStateChangeListener(closing)
            removeButtons()
        }

        private fun removeButtons() {
            prompt.remove()
            undoPrompt.remove()
        }

        fun hasActivity(activity: Activity): Boolean =
            contexts().any { unwrapActivity(it) === activity }

        fun currentSnapshot(): PlaybackSnapshot? {
            val livePage = runCatching { player.page() }.getOrNull()
            val current = livePage ?: page ?: return null
            val pos = runCatching { player.position() }.getOrNull() ?: lastPosition
            // A page the session has not adopted yet must not inherit the previous video's duration.
            val durationMs = if (livePage != null && livePage != page) 0L else duration.coerceAtLeast(0).toLong()
            return PlaybackSnapshot(
                page = current,
                bvid = Bvid.of(current.aid),
                positionMs = pos.coerceAtLeast(0).toLong(),
                durationMs = durationMs,
            )
        }

        fun refetchIfShowing(target: VideoPage) {
            if (page != target || !live()) return
            request?.release()
            fetch(target)
        }

        /** A review or undo is an explicit request to watch the segment, even if its marks are still loading. */
        fun seekForReview(expected: VideoPage, position: Long): Boolean {
            if (!live() || page != expected || player.page() != expected || position !in 0L until duration.toLong()) {
                return false
            }
            cancelRecheck()
            playback.sought()
            poiHandledPage = expected
            promptedSegment = null
            prompt.dismiss()
            undoPrompt.dismiss()
            reviewTarget = if (!loaded) position.toInt() else null
            skipper.suppressAt(position.toInt())
            return player.seekTo(position.toInt())
        }

        private fun cancelRecheck() {
            if (recheckPending) main.removeCallbacks(recheck)
            recheckPending = false
        }

        fun onTick(position: Int, length: Int) {
            if (!live()) {
                if (wasLive || request != null) {
                    wasLive = false
                    resetPage(null, 0)
                }
                return
            }
            wasLive = true
            syncPage(length)
            if (page == null || position < 0) return
            lastPosition = position
            playback.sample(position, SystemClock.elapsedRealtime(), player.speed())
            if (duration <= 0 || (!loaded && all == Marks.NONE)) return
            dismissPromptIfOutside(position)
            if (maybeHandleHighlight(position, automaticOnly = true)) return
            if (firstStep) {
                firstStep = false
                if (playback.continuousIntro) skipper.allowLateIntro()
            }
            val step = skipper.step(position, playback.speed)
            handleStep(step, position)
            if (step !is Step.Skip && step !is Step.Prompt && !prompt.isShowing && !undoPrompt.isShowing) {
                maybeHandleHighlight(position, automaticOnly = false)
            }
        }

        private fun dismissPromptIfOutside(position: Int) {
            val seg = promptedSegment ?: return
            if (position < seg.start || position >= seg.end) {
                promptedSegment = null
                prompt.dismiss()
            }
        }

        private fun handleStep(step: Step, position: Int) {
            when (step) {
                is Step.Skip -> {
                    val segment = step.segment
                    jump(segment.category, position, segment.end, segment.start, segment.uuids, EventCode.SPONSOR_SKIP_DECIDED)
                }
                is Step.Prompt -> promptManualSkip(step.segment)
                is Step.Recheck -> if (!recheckPending) {
                    recheckPending = true
                    recheckAtPos = position
                    main.postDelayed(recheck, step.afterMs.toLong())
                }
                Step.Play -> Unit
            }
        }

        private fun syncPage(length: Int = 0) {
            val now = player.page()
            if (now != page) {
                resetPage(now, length)
            } else if ((length > 0 && length != duration) || modes !== SponsorSkip.modesStamp) {
                if (length > 0) duration = length
                applyMarks(all, forceSkipperReset = false)
            }
            if (now != null && !loaded && request == null && SystemClock.elapsedRealtime() >= retryAt) fetch(now)
        }

        private fun resetPage(now: VideoPage?, length: Int) {
            cancelRecheck()
            request?.let {
                note(EventCode.SPONSOR_LOOKUP_DROPPED)
                it.release()
            }
            request = null
            lookupFailed = false
            notedMarks = null
            stateGeneration++
            page = now
            duration = length.coerceAtLeast(0)
            lastPosition = 0
            retryAt = 0L
            loaded = false
            firstStep = true
            removeButtons()
            playback = SponsorPlayback()
            reviewTarget = null
            poiHandledPage = null
            promptedSegment = null
            applyMarks(Marks.NONE, forceSkipperReset = true)
        }

        private fun jump(category: SegmentCategory, from: Int, end: Int, back: Int, uuids: List<String>, because: EventCode) {
            val current = page ?: return
            val to = minOf(end, duration)
            if (to <= from) return
            note(because)
            cancelRecheck()
            playback.sought()
            reviewTarget = null
            promptedSegment = null
            prompt.dismiss()
            undoPrompt.dismiss()
            if (!player.seekTo(to)) return note(EventCode.SPONSOR_SEEK_FAILED)
            note(EventCode.SPONSOR_SEEK_DONE)
            val distance = (to - from).toLong()
            val report = SponsorSkip.reportViews
            val commit = Runnable {
                skipped(distance)
                if (report) reportViewed(uuids)
            }
            val activity = promptActivity()
            if (!SponsorSkip.showUndo || activity == null) {
                commit.run()
                return
            }
            val shown = undoPrompt.show(
                activity = activity,
                title = if (category == SegmentCategory.POI_HIGHLIGHT) "已空降精彩片段" else "已跳过${category.label}",
                subtitle = "跳过时长 ${Timecode.precise(distance)}",
                actionLabel = "撤销",
                accentColor = category.color,
                durationMs = UNDO_MS,
                atTop = player.inWindow,
                clearanceDp = player.buttonClearanceDp,
            ) {
                guarded {
                    if (seekForReview(current, back.toLong())) {
                        note(EventCode.SPONSOR_UNDONE)
                        main.removeCallbacks(commit)
                    }
                }
            }
            if (shown) main.postDelayed(commit, UNDO_MS) else commit.run()
        }

        private fun promptManualSkip(segment: Segment) {
            val activity = promptActivity()
            if (activity == null) {
                note(EventCode.SPONSOR_PROMPT_HIDDEN)
                anyContext()?.let { Toast.makeText(it, "进入${segment.category.label}片段", Toast.LENGTH_SHORT).show() }
                return
            }
            promptedSegment = segment
            val range = "${Timecode.precise(segment.start.toLong())} – ${Timecode.precise(segment.end.toLong())}"
            val gen = stateGeneration
            val shown = prompt.show(
                activity = activity,
                title = segment.category.label,
                subtitle = range,
                actionLabel = "跳过",
                accentColor = segment.category.color,
                above = undoPrompt,
                atTop = player.inWindow,
                clearanceDp = player.buttonClearanceDp,
            ) {
                guarded {
                    promptedSegment = null
                    if (gen != stateGeneration || !live()) return@guarded
                    if (SponsorSkip.mode(segment.category) != SegmentMode.MANUAL) return@guarded
                    val currentPos = player.position() ?: return@guarded
                    if (currentPos < segment.start || currentPos >= segment.end) return@guarded
                    if (player.page() != page) return@guarded
                    jump(segment.category, currentPos, segment.end, segment.start, segment.uuids, EventCode.SPONSOR_MANUAL_CHOSEN)
                }
            }
            note(if (shown) EventCode.SPONSOR_PROMPTED else EventCode.SPONSOR_PROMPT_HIDDEN)
        }

        /** Returns true if an automatic highlight jump was executed (skipping further ticks on the old position). */
        private fun maybeHandleHighlight(position: Int, automaticOnly: Boolean): Boolean {
            val currentPage = page ?: return false
            if (poiHandledPage == currentPage || snapshot.highlights.isEmpty()) return false
            val mode = SponsorSkip.mode(SegmentCategory.POI_HIGHLIGHT)
            if (mode != SegmentMode.SKIP && mode != SegmentMode.MANUAL) return false
            val automatic = mode == SegmentMode.SKIP && position < POI_AUTO_WINDOW_MS && playback.continuousIntro
            if (automaticOnly != automatic) return false
            val valid = snapshot.highlights.firstOrNull {
                it.timeMs - position > POI_MIN_AHEAD_MS
            } ?: return false
            if (automatic) {
                poiHandledPage = currentPage
                jump(SegmentCategory.POI_HIGHLIGHT, position, valid.timeMs, position, listOf(valid.uuid), EventCode.SPONSOR_SKIP_DECIDED)
                return true
            }
            // Late or manual highlights wait until the current skip/undo button has cleared.
            val activity = promptActivity()
            if (activity == null) {
                // Asked again with every tick until there is one.
                if (hiddenNotedFor != currentPage) note(EventCode.SPONSOR_PROMPT_HIDDEN)
                hiddenNotedFor = currentPage
                return false
            }
            poiHandledPage = currentPage
            val gen = stateGeneration
            val shown = prompt.show(
                activity = activity,
                title = SegmentCategory.POI_HIGHLIGHT.label,
                subtitle = Timecode.precise(valid.timeMs.toLong()),
                actionLabel = "空降",
                accentColor = SegmentCategory.POI_HIGHLIGHT.color,
                atTop = player.inWindow,
                clearanceDp = player.buttonClearanceDp,
            ) {
                guarded {
                    if (gen != stateGeneration || !live()) return@guarded
                    val currentMode = SponsorSkip.mode(SegmentCategory.POI_HIGHLIGHT)
                    if (currentMode != SegmentMode.SKIP && currentMode != SegmentMode.MANUAL) return@guarded
                    val currentPos = player.position() ?: return@guarded
                    if (currentPos >= valid.timeMs) return@guarded
                    if (player.page() != currentPage || valid !in snapshot.highlights) return@guarded
                    jump(SegmentCategory.POI_HIGHLIGHT, currentPos, valid.timeMs, currentPos, listOf(valid.uuid), EventCode.SPONSOR_MANUAL_CHOSEN)
                }
            }
            note(if (shown) EventCode.SPONSOR_PROMPTED else EventCode.SPONSOR_PROMPT_HIDDEN)
            return false
        }

        private fun reportViewed(uuids: List<String>) {
            if (!SponsorSkip.reportViews || uuids.isEmpty()) return
            for (uuid in uuids) {
                if (uuid.isBlank()) continue
                reporter.execute {
                    try {
                        SponsorHttp.api.reportViewed(uuid)
                    } catch (_: Throwable) {
                    }
                }
            }
        }

        private fun fetch(wanted: VideoPage) {
            operation = Trail.operation()
            val lease = lookups.acquire(wanted, operation)
            request = lease
            note(EventCode.SPONSOR_LOOKUP)
            lease.result.whenComplete { data, error ->
                main.post {
                    guarded {
                        if (request !== lease) return@guarded
                        request = null
                        lease.release()
                        if (!live()) return@guarded
                        if (error != null) {
                            logFetchError(error)
                            loaded = false
                            lookupFailed = true
                            note(EventCode.SPONSOR_LOOKUP_FAILED)
                            retryAt = SystemClock.elapsedRealtime() + RETRY_MS
                            return@guarded
                        }
                        if (player.page() != wanted) return@guarded
                        if (lookupFailed) note(EventCode.SPONSOR_RECOVERED)
                        lookupFailed = false
                        loaded = true
                        applyMarks(data.marks, forceSkipperReset = false)
                        announce(data.marks)
                    }
                }
            }
        }

        /** Filters [marks] by duration before merging for both progress bar rendering and [Skipper]. */
        private fun applyMarks(marks: Marks, forceSkipperReset: Boolean) {
            val marksChanged = all != marks || modes !== SponsorSkip.modesStamp
            all = marks
            modes = SponsorSkip.modesStamp
            val validSegments = marks.segments.filter {
                it.start < duration && SponsorBlock.matchesDuration(it.videoDurationMs, duration)
            }
            val validHighlights = marks.highlights.filter {
                it.timeMs < duration && SponsorBlock.matchesDuration(it.videoDurationMs, duration)
            }
            matching = validSegments.size + validHighlights.size
            val segments = SponsorSkip.marked(validSegments)
            val highlights = SponsorSkip.markedHighlights(validHighlights)
            val auto = SponsorSkip.skippable(validSegments)
            val manual = SponsorSkip.manual(validSegments)
            val nextKey = auto to manual
            val listsChanged = nextKey != skipperKey
            if (marksChanged || listsChanged || highlights != snapshot.highlights) {
                stateGeneration++
                prompt.dismiss()
                promptedSegment = null
                cancelRecheck()
            }
            if (forceSkipperReset || listsChanged) {
                skipperKey = nextKey
                skipper = Skipper(auto, manual)
                reviewTarget?.let(skipper::suppressAt)
                reviewTarget = null
            }
            if (marksChanged || forceSkipperReset) updateTitleBadge()
            snapshot = BarSnapshot(segments, highlights, duration)
            invalidateBars()
            noteState()
        }

        /** Whether the title carries the badge now. */
        var labelled = false
            private set

        fun updateTitleBadge() {
            val before = labelled
            labelled = live() && SponsorSkip.shownLabel(all.full) == FullLabel.SPONSOR
            if (player is NewPlayer) {
                if (labelled != before) newTitle.refresh()
                return
            }
            val activity = anyActivity() ?: return
            try {
                titleBadge.update(activity, labelled)
            } catch (e: Exception) {
                log.warn("sponsor: cannot update title badge", e)
            }
        }

        /** Says so when the whole video carries a label that shows, once as the page's marks arrive. */
        private fun announce(marks: Marks) {
            val label = SponsorSkip.shownLabel(marks.full) ?: return
            anyContext()?.let { Toast.makeText(it, "本视频为${label.label}视频", Toast.LENGTH_LONG).show() }
        }

        private fun invalidateBars() {
            bars.forEach { it.get()?.view?.invalidate() }
        }

        private fun contexts(): Sequence<Context> = sequence {
            player.context?.let { yield(it) }
            for (bar in bars) bar.get()?.let { yield(it.view.context) }
        }

        private fun anyContext(): Context? = contexts().firstOrNull()

        private fun anyActivity(): Activity? = contexts().firstNotNullOfOrNull(::unwrapActivity)

        /** Where a button can show: a small window borrows the page behind it, which it has none of over the home screen. */
        private fun promptActivity(): Activity? = anyActivity() ?: if (player.inWindow) pageOnScreen() else null
    }

    private val topActivity by lazy {
        runCatching { classLoader.load("com.bilibili.base.BiliContext").publicMethod("topActivity") }.getOrNull()
    }

    private fun pageOnScreen(): Activity? = runCatching { topActivity?.invoke(null) as Activity? }.getOrNull()
        ?.takeIf { it.window.decorView.windowVisibility == View.VISIBLE }

    private fun logFetchError(t: Throwable) {
        if (fetchErrorLogged) return
        fetchErrorLogged = true
        log.info("sponsor: no segments this time, ${Thrown.describe(t)}")
    }

    private companion object {
        const val LINE_TAG = "SimpleProgressFunctionWidget"
        const val UNDO_MS = 5_000L
        const val WINDOW_STEP_MS = 500L
        const val RETRY_MS = 60_000L
        const val POI_MIN_AHEAD_MS = 1_000
        const val POI_AUTO_WINDOW_MS = 2_500
    }
}

internal fun unwrapActivity(context: Context?): Activity? {
    var current = context
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}
