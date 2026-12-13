package io.github.bilienhancer.hook

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.Toast
import io.github.bilienhancer.core.Bvid
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.Marks
import io.github.bilienhancer.core.Players
import io.github.bilienhancer.core.Segment
import io.github.bilienhancer.core.SponsorBlock
import io.github.bilienhancer.core.SponsorSkip
import io.github.bilienhancer.core.Skipper
import io.github.bilienhancer.core.Step
import io.github.bilienhancer.core.VideoPage
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.Executors

/**
 * Colors the community-marked segments of the video a player plays on its progress bars, each in its category's color,
 * and skips a segment of a category set to skip when playback enters it. The page's segments are kept whole, so a change
 * of the category modes takes effect without a new fetch. A label of the whole video shows as a toast when
 * the page's marks arrive. Everything runs on the main thread except the fetch, whose result is posted back. Whatever the host side throws goes to [fail], which turns the feature off in place.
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
    private val fetcher by lazy {
        Executors.newSingleThreadExecutor { task -> Thread(task, "BiliEnhancer-sponsor").apply { isDaemon = true } }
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
        private var recheckPending = false
        private var fetching = false
        private var retryAt = 0L

        private var all = Marks.NONE
        private var modes: Any? = null

        /** What the bars draw: the segments of the page whose category is not off. */
        var segments: List<Segment> = emptyList()
            private set
        var duration = 0
            private set

        private val recheck = Runnable {
            recheckPending = false
            guarded {
                val core = core.get() ?: return@guarded
                if (live()) (skipper.step(api.position(core)) as? Step.Skip)?.let { skip(core, it.segment) }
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

        /** What to paint: the segments of the page the player is on, which the draw checks itself because it may come before a tick. */
        fun snapshot(): Pair<List<Segment>, Int> {
            syncPage()
            return segments to duration
        }

        private fun onTick(position: Int, length: Int) {
            if (!live()) return
            if (length != duration) {
                duration = length
                invalidateBars()
            }
            syncPage()
            when (val step = skipper.step(position)) {
                is Step.Skip -> core.get()?.let { skip(it, step.segment) }
                is Step.Recheck -> if (!recheckPending) {
                    recheckPending = true
                    main.postDelayed(recheck, step.afterMs.toLong())
                }
                Step.Play -> Unit
            }
        }

        private fun syncPage() {
            if (modes !== SponsorSkip.modesStamp) show(all)
            val now = director.get()?.let { api.page(it) }
            if (now != page) {
                page = now
                fetching = false
                retryAt = 0L
                val known = now?.let { cache[it] }
                show(known ?: Marks.NONE)
                known?.let(::announce)
            }
            val wanted = page
            if (wanted != null && !fetching && cache[wanted] == null && SystemClock.elapsedRealtime() >= retryAt) fetch(wanted)
        }

        private fun skip(core: Any, segment: Segment) {
            val to = if (duration > 0) minOf(segment.end, duration) else segment.end
            log.info("sponsor: skip ${segment.category.key} ${segment.start}..${segment.end} to $to")
            api.seekTo(core, to)
            skipped()
            bars.firstNotNullOfOrNull { it.get() }?.let { Toast.makeText(it.context, "已跳过${segment.category.label}", Toast.LENGTH_SHORT).show() }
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
            log.info("sponsor: ${reply.segments.size} segment(s), full ${reply.full?.key} for av${wanted.aid} cid ${wanted.cid}")
            show(reply)
            announce(reply)
        }

        /** Takes [marks] as the page's, with the category modes as they are now. */
        private fun show(marks: Marks) {
            all = marks
            modes = SponsorSkip.modesStamp
            segments = SponsorSkip.marked(marks.segments)
            skipper = Skipper(SponsorSkip.skippable(marks.segments))
            invalidateBars()
        }

        /** Says so when the whole video carries a label that shows, once as the page's marks arrive. */
        private fun announce(marks: Marks) {
            val label = SponsorSkip.shownLabel(marks.full) ?: return
            bars.firstNotNullOfOrNull { it.get() }?.let { Toast.makeText(it.context, "本视频为${label.label}视频", Toast.LENGTH_LONG).show() }
        }

        private fun invalidateBars() {
            bars.forEach { it.get()?.invalidate() }
        }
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
    }
}
