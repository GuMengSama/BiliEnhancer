package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.Toast
import io.github.bilienhancer.core.Bvid
import io.github.bilienhancer.core.Highlight
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.Marks
import io.github.bilienhancer.core.Players
import io.github.bilienhancer.core.Segment
import io.github.bilienhancer.core.SegmentCategory
import io.github.bilienhancer.core.SegmentMode
import io.github.bilienhancer.core.Skipper
import io.github.bilienhancer.core.SponsorBlock
import io.github.bilienhancer.core.SponsorContributor
import io.github.bilienhancer.core.SponsorSkip
import io.github.bilienhancer.core.Step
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
    private val skipped: () -> Unit,
) : Players {
    private val api by lazy { PlayerApi(classLoader) }
    private val sessions = WeakHashMap<Any, Session>()
    private val cache = object : LinkedHashMap<VideoPage, Marks>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<VideoPage, Marks>) = size > CACHE_SIZE
    }
    private val main = Handler(Looper.getMainLooper())
    private val prompt = SponsorManualPrompt()
    private val fetcher by lazy {
        Executors.newSingleThreadExecutor { task -> Thread(task, "BiliEnhancer-sponsor").apply { isDaemon = true } }
    }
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

    override fun seekBar(bar: Any, container: Any) {
        session(container).attach(bar as View, Track.SEEK_BAR)
    }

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

    /** Returns the live playback position of [expectedPage] inside [activity], or null if the page changed. */
    internal fun livePositionFor(activity: Activity, expectedPage: VideoPage): Long? {
        val target = sessions.values.firstOrNull { it.hasActivity(activity) } ?: return null
        val snap = target.currentSnapshot() ?: return null
        return if (snap.page == expectedPage) snap.positionMs else null
    }

    /** Clears cached marks for [page] and triggers a fresh fetch (called after submitting a new segment). */
    internal fun refreshPage(page: VideoPage) {
        main.post {
            cache.remove(page)
            sessions.values.forEach { it.refetchIfShowing(page) }
        }
    }

    private fun session(container: Any): Session {
        val core = api.core(container)
        return sessions.getOrPut(core) { Session(core, api.director(container)) }
    }

    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            fail(t)
        }
    }

    private inner class Session(coreService: Any, directorService: Any) {
        private val core = WeakReference(coreService)
        private val director = WeakReference(directorService)
        private val bars = ArrayList<WeakReference<View>>()
        private var page: VideoPage? = null
        private var skipper = Skipper(emptyList())
        private var skipperKey: Pair<List<Segment>, List<Segment>> = emptyList<Segment>() to emptyList()
        private var recheckPending = false
        private var fetching = false
        private var retryAt = 0L
        private var poiHandledPage: VideoPage? = null
        private var promptedSegment: Segment? = null
        private var lastPosition = 0
        private var stateGeneration = 0
        private var recheckAtPos = 0
        private var wasLive = false

        private var all = Marks.NONE
        private var modes: Any? = null

        /** What the bars draw: duration-valid segments and highlights whose category is not off. */
        var segments: List<Segment> = emptyList()
            private set
        var highlights: List<Highlight> = emptyList()
            private set
        var duration = 0
            private set

        private val recheck = Runnable {
            recheckPending = false
            guarded {
                val before = page
                syncPage()
                if (page != before) return@guarded
                val c = core.get() ?: return@guarded
                if (!live()) return@guarded
                val nowPos = api.position(c)
                // Paused: the position did not move, so another Recheck would spin until the next real tick.
                if (nowPos == recheckAtPos) return@guarded
                handleStep(c, skipper.step(nowPos), nowPos)
            }
        }

        init {
            api.observe(coreService) { position, length -> guarded { onTick(position, length) } }
        }

        fun attach(view: View, track: Track) {
            bars.removeAll { it.get() == null }
            if (bars.any { it.get() === view }) return
            bars.add(WeakReference(view))
            val bar = SegmentBar(view, track, live, fail) { snapshot() }
            view.overlay.add(bar)
            view.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> bar.setBounds(0, 0, v.width, v.height) }
            bar.setBounds(0, 0, view.width, view.height)
        }

        fun hasActivity(activity: Activity): Boolean =
            bars.any { unwrapActivity(it.get()?.context) === activity }

        fun currentSnapshot(): PlaybackSnapshot? {
            val livePage = director.get()?.let { runCatching { api.page(it) }.getOrNull() }
            val current = livePage ?: page ?: return null
            val pos = core.get()?.let { runCatching { api.position(it) }.getOrNull() } ?: lastPosition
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
            if (page != target) return
            fetching = false
            retryAt = 0L
            fetch(target)
        }

        /** What to paint: the segments and highlights of the page the player is on. */
        fun snapshot(): BarSnapshot {
            syncPage()
            return BarSnapshot(segments, highlights, duration)
        }

        private fun onTick(position: Int, length: Int) {
            lastPosition = position
            if (!live()) {
                if (wasLive) {
                    wasLive = false
                    stateGeneration++
                    main.removeCallbacks(recheck)
                    recheckPending = false
                    promptedSegment = null
                    prompt.dismiss()
                }
                return
            }
            wasLive = true
            // Ignore transient 0/negative lengths so Skipper state is not reset unnecessarily.
            if (length > 0 && length != duration) {
                duration = length
                applyMarks(all, forceSkipperReset = false)
            }
            syncPage()
            dismissPromptIfOutside(position)
            if (maybeHandleHighlight(position)) return
            handleStep(core.get() ?: return, skipper.step(position), position)
        }

        private fun dismissPromptIfOutside(position: Int) {
            val seg = promptedSegment ?: return
            if (position < seg.start || position >= seg.end) {
                promptedSegment = null
                prompt.dismiss()
            }
        }

        private fun handleStep(coreObj: Any, step: Step, position: Int) {
            when (step) {
                is Step.Skip -> skip(coreObj, step.segment)
                is Step.Prompt -> promptManualSkip(coreObj, step.segment)
                is Step.Recheck -> if (!recheckPending) {
                    recheckPending = true
                    recheckAtPos = position
                    main.postDelayed(recheck, step.afterMs.toLong())
                }
                Step.Play -> Unit
            }
        }

        private fun syncPage() {
            if (modes !== SponsorSkip.modesStamp) applyMarks(all, forceSkipperReset = true)
            val now = director.get()?.let { api.page(it) }
            if (now != page) {
                main.removeCallbacks(recheck)
                recheckPending = false
                stateGeneration++
                page = now
                fetching = false
                retryAt = 0L
                poiHandledPage = null
                promptedSegment = null
                prompt.dismiss()
                val known = now?.let { cache[it] }
                applyMarks(known ?: Marks.NONE, forceSkipperReset = true)
                known?.let(::announce)
            }
            val wanted = page
            if (wanted != null && !fetching && cache[wanted] == null && SystemClock.elapsedRealtime() >= retryAt) fetch(wanted)
        }

        private fun skip(coreObj: Any, segment: Segment) {
            val to = if (duration > 0) minOf(segment.end, duration) else segment.end
            log.info("sponsor: skip ${segment.category.key} ${segment.start}..${segment.end} to $to")
            api.seekTo(coreObj, to)
            skipped()
            reportViewed(segment.uuids)
            anyContext()?.let { Toast.makeText(it, "已跳过${segment.category.label}", Toast.LENGTH_SHORT).show() }
        }

        private fun promptManualSkip(coreObj: Any, segment: Segment) {
            val activity = anyActivity()
            if (activity == null) {
                anyContext()?.let { Toast.makeText(it, "进入${segment.category.label}片段", Toast.LENGTH_SHORT).show() }
                return
            }
            promptedSegment = segment
            val range = "${SponsorContributor.formatTime(segment.start.toLong())} – ${SponsorContributor.formatTime(segment.end.toLong())}"
            val gen = stateGeneration
            prompt.show(
                activity = activity,
                title = segment.category.label,
                subtitle = range,
                actionLabel = "跳过",
                accentColor = segment.category.color,
            ) {
                guarded {
                    promptedSegment = null
                    if (gen != stateGeneration || !live()) return@guarded
                    if (SponsorSkip.mode(segment.category) != SegmentMode.MANUAL) return@guarded
                    val currentPos = api.position(coreObj)
                    if (currentPos < segment.start || currentPos >= segment.end) return@guarded
                    val to = if (duration > 0) minOf(segment.end, duration) else segment.end
                    log.info("sponsor: manual skip ${segment.category.key} ${segment.start}..${segment.end} to $to")
                    api.seekTo(coreObj, to)
                    skipped()
                    reportViewed(segment.uuids)
                }
            }
        }

        /** Returns true if an automatic highlight jump was executed (skipping further ticks on the old position). */
        private fun maybeHandleHighlight(position: Int): Boolean {
            val currentPage = page ?: return false
            if (poiHandledPage == currentPage) return false
            val mode = SponsorSkip.mode(SegmentCategory.POI_HIGHLIGHT)
            if (mode != SegmentMode.SKIP && mode != SegmentMode.MANUAL) return false
            val valid = highlights.firstOrNull {
                (duration <= 0 || it.timeMs < duration) && it.timeMs > position + POI_MIN_AHEAD_MS
            } ?: return false
            poiHandledPage = currentPage
            val coreObj = core.get() ?: return false
            if (mode == SegmentMode.SKIP && position < POI_AUTO_WINDOW_MS) {
                log.info("sponsor: auto jump poi_highlight to ${valid.timeMs}")
                api.seekTo(coreObj, valid.timeMs)
                skipped()
                if (valid.uuid.isNotEmpty()) reportViewed(listOf(valid.uuid))
                anyContext()?.let { Toast.makeText(it, "已空降精彩片段", Toast.LENGTH_SHORT).show() }
                return true
            }
            // Either MANUAL mode, or SKIP mode whose marks arrived after the auto-jump window: offer manual jump.
            val activity = anyActivity() ?: return false
            val gen = stateGeneration
            prompt.show(
                activity = activity,
                title = SegmentCategory.POI_HIGHLIGHT.label,
                subtitle = SponsorContributor.formatTime(valid.timeMs.toLong()),
                actionLabel = "空降",
                accentColor = SegmentCategory.POI_HIGHLIGHT.color,
            ) {
                guarded {
                    if (gen != stateGeneration || !live()) return@guarded
                    val currentMode = SponsorSkip.mode(SegmentCategory.POI_HIGHLIGHT)
                    if (currentMode != SegmentMode.SKIP && currentMode != SegmentMode.MANUAL) return@guarded
                    val currentPos = api.position(coreObj)
                    if (currentPos >= valid.timeMs) return@guarded
                    log.info("sponsor: manual jump poi_highlight to ${valid.timeMs}")
                    api.seekTo(coreObj, valid.timeMs)
                    skipped()
                    if (valid.uuid.isNotEmpty()) reportViewed(listOf(valid.uuid))
                }
            }
            return false
        }

        private fun reportViewed(uuids: List<String>) {
            if (!SponsorSkip.reportViews || uuids.isEmpty()) return
            for (uuid in uuids) {
                if (uuid.isBlank()) continue
                reporter.execute {
                    try {
                        SponsorHttp.reportViewed(uuid)
                    } catch (_: Throwable) {
                    }
                }
            }
        }

        private fun fetch(wanted: VideoPage) {
            fetching = true
            val bvid = Bvid.of(wanted.aid)
            fetcher.execute {
                val reply = try {
                    SponsorBlock.parse(SponsorFetch.get(bvid, log), bvid, wanted)
                } catch (t: Throwable) {
                    logFetchError(t)
                    null
                }
                main.post { guarded { onFetched(wanted, reply) } }
            }
        }

        private fun onFetched(wanted: VideoPage, reply: Marks?) {
            if (reply != null) cache[wanted] = reply
            if (page != wanted) return
            fetching = false
            if (reply == null) {
                retryAt = SystemClock.elapsedRealtime() + RETRY_MS
                return
            }
            log.info(
                "sponsor: ${reply.segments.size} segment(s), ${reply.highlights.size} highlight(s), " +
                    "full ${reply.full?.key} for av${wanted.aid} cid ${wanted.cid}",
            )
            applyMarks(reply, forceSkipperReset = true)
            announce(reply)
        }

        /** Filters [marks] by duration before merging for both progress bar rendering and [Skipper]. */
        private fun applyMarks(marks: Marks, forceSkipperReset: Boolean) {
            val marksChanged = all != marks || modes !== SponsorSkip.modesStamp
            all = marks
            modes = SponsorSkip.modesStamp
            val validSegments = marks.segments.filter { SponsorBlock.matchesDuration(it.videoDurationMs, duration) }
            val validHighlights = marks.highlights.filter { SponsorBlock.matchesDuration(it.videoDurationMs, duration) }
            segments = SponsorSkip.marked(validSegments)
            highlights = SponsorSkip.markedHighlights(validHighlights)
            val auto = SponsorSkip.skippable(validSegments)
            val manual = SponsorSkip.manual(validSegments)
            val nextKey = auto to manual
            val listsChanged = nextKey != skipperKey
            if (marksChanged || listsChanged) stateGeneration++
            if (forceSkipperReset || listsChanged) {
                skipperKey = nextKey
                skipper = Skipper(auto, manual)
            }
            val prompted = promptedSegment
            if (prompted != null && prompted !in manual) {
                promptedSegment = null
                prompt.dismiss()
            }
            invalidateBars()
        }

        /** Says so when the whole video carries a label that shows, once as the page's marks arrive. */
        private fun announce(marks: Marks) {
            val label = SponsorSkip.shownLabel(marks.full) ?: return
            anyContext()?.let { Toast.makeText(it, "本视频为${label.label}视频", Toast.LENGTH_LONG).show() }
        }

        private fun invalidateBars() {
            bars.forEach { it.get()?.invalidate() }
        }

        private fun anyContext(): Context? = bars.firstNotNullOfOrNull { it.get()?.context }

        private fun anyActivity(): Activity? = bars.firstNotNullOfOrNull { unwrapActivity(it.get()?.context) }
    }

    private fun logFetchError(t: Throwable) {
        if (fetchErrorLogged) return
        fetchErrorLogged = true
        log.info("sponsor: no segments this time, ${t.javaClass.simpleName}: ${t.message}")
    }

    private companion object {
        const val LINE_TAG = "SimpleProgressFunctionWidget"
        const val CACHE_SIZE = 32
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
