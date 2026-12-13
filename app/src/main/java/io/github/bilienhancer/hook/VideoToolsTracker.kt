package io.github.bilienhancer.hook

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.bilienhancer.core.Bvid
import io.github.bilienhancer.core.CapturedPlayInfo
import io.github.bilienhancer.core.CapturedVideoMeta
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.VideoObserver
import io.github.bilienhancer.core.VideoPage
import io.github.bilienhancer.core.VideoToolsCodec
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Resolved video identity and passively captured stream/archive metadata for one detail activity. */
internal data class VideoPageContext(
    val bvid: String,
    val aid: Long,
    val cid: Long,
    val meta: CapturedVideoMeta?,
    val playInfo: CapturedPlayInfo?,
)

/**
 * Host-side tracker for [io.github.bilienhancer.core.VideoTools].
 *
 * Passively records `PlayViewUniteReply` and `ViewReply` metadata by `(aid, cid)` / `bvid`, and binds
 * detail activities to their live player container so multi-P pages and stacked activities resolve their
 * own exact video identity and support seeking from AI summary timestamps.
 */
internal class VideoToolsTracker(
    private val classLoader: ClassLoader,
    private val log: Logger,
    private val fallbackSnapshot: (Activity) -> PlaybackSnapshot?,
) : VideoObserver {
    private class BoundPlayer(
        val core: WeakReference<Any>,
        val director: WeakReference<Any>,
    )

    private val api by lazy { PlayerApi(classLoader) }
    private val lock = Any()
    private val boundPlayers = WeakHashMap<Activity, BoundPlayer>()
    private val playByPage = lruMap<VideoPage, CapturedPlayInfo>(CACHE_SIZE)
    private val playByAid = lruMap<Long, CapturedPlayInfo>(CACHE_SIZE)
    private val metaByBvid = lruMap<String, CapturedVideoMeta>(CACHE_SIZE)
    private val metaByAid = lruMap<Long, CapturedVideoMeta>(CACHE_SIZE)

    override fun onPlayView(info: CapturedPlayInfo) {
        if (info.aid <= 0L || info.cid <= 0L) return
        synchronized(lock) {
            playByPage[VideoPage(info.aid, info.cid)] = info
            playByAid[info.aid] = info
        }
    }

    override fun onViewMeta(meta: CapturedVideoMeta) {
        synchronized(lock) {
            if (meta.bvid.isNotEmpty()) metaByBvid[meta.bvid] = meta
            if (meta.aid > 0L) metaByAid[meta.aid] = meta
        }
    }

    override fun onSeekBar(bar: Any, container: Any) {
        val view = bar as? View ?: return
        val activity = unwrapActivity(view.context) ?: return
        try {
            val bound = BoundPlayer(
                core = WeakReference(api.core(container)),
                director = WeakReference(api.director(container)),
            )
            synchronized(lock) {
                boundPlayers[activity] = bound
            }
        } catch (t: Throwable) {
            log.warn("video tools: failed to bind player container", t)
        }
    }

    /** Seeks the player attached to [activity] to [positionMs]. Returns true when a bound player handled it. */
    fun seekTo(activity: Activity, expectedBvid: String, expectedCid: Long, positionMs: Long): Boolean {
        val bound = synchronized(lock) { boundPlayers[activity] } ?: return false
        fun invalidate(): Boolean {
            synchronized(lock) {
                if (boundPlayers[activity] === bound) boundPlayers.remove(activity)
            }
            return false
        }
        if (positionMs !in 0L..Int.MAX_VALUE.toLong()) return invalidate()
        val core = bound.core.get() ?: return invalidate()
        return try {
            val page = bound.director.get()?.let(api::page) ?: return invalidate()
            if (Bvid.of(page.aid) != expectedBvid || (expectedCid > 0L && page.cid != expectedCid)) return invalidate()
            if (synchronized(lock) { boundPlayers[activity] !== bound }) return false
            api.seekTo(core, positionMs.toInt())
            true
        } catch (t: Throwable) {
            log.warn("video tools: seekTo($positionMs) failed", t)
            invalidate()
        }
    }

    /** Resolves the best available video identity and captured metadata for [activity]. */
    fun resolve(activity: Activity): VideoPageContext? {
        val live = livePlaybackOf(activity)
        val livePage = live?.page ?: fallbackSnapshot(activity)?.page
        val intentIdentity = extractFromIntent(activity)
        val viewBvid = if (livePage == null && intentIdentity.bvid == null) extractBvidFromViews(activity) else null

        synchronized(lock) {
            val aid = livePage?.aid
                ?: intentIdentity.aid?.takeIf { it in Bvid.AIDS }
                ?: intentIdentity.bvid?.let { metaByBvid[it]?.aid }
                ?: viewBvid?.let { metaByBvid[it]?.aid }
                ?: 0L

            val bvid = when {
                aid in Bvid.AIDS -> Bvid.of(aid)
                intentIdentity.bvid != null -> intentIdentity.bvid
                viewBvid != null -> viewBvid
                else -> return null
            }

            val meta = metaByBvid[bvid] ?: aid.takeIf { it > 0L }?.let { metaByAid[it] }
            val cid = livePage?.cid
                ?: intentIdentity.cid?.takeIf { it > 0L }
                ?: meta?.cid?.takeIf { it > 0L }
                ?: 0L

            val capturedPlay = when {
                aid > 0L && cid > 0L -> playByPage[VideoPage(aid, cid)]
                aid > 0L -> playByAid[aid]
                else -> null
            }
            val playInfo = if (capturedPlay != null && live != null && live.page.aid == aid && (cid <= 0L || live.page.cid == cid)) {
                VideoToolsCodec.applyLiveSelection(
                    play = capturedPlay,
                    liveQuality = live.quality,
                    liveAudioId = live.audioId,
                    liveVideoUrl = live.videoUrl,
                    liveAudioUrl = live.audioUrl,
                )
            } else {
                capturedPlay
            }

            return VideoPageContext(
                bvid = bvid,
                aid = aid.takeIf { it > 0L } ?: meta?.aid ?: playInfo?.aid ?: 0L,
                cid = cid.takeIf { it > 0L } ?: playInfo?.cid ?: 0L,
                meta = meta,
                playInfo = playInfo,
            )
        }
    }

    private class LivePlayback(
        val page: VideoPage,
        val quality: Int,
        val audioId: Int,
        val videoUrl: String,
        val audioUrl: String,
    )

    private fun livePlaybackOf(activity: Activity): LivePlayback? {
        val bound = synchronized(lock) { boundPlayers[activity] } ?: return null
        val director = bound.director.get() ?: return null
        val page = runCatching { api.page(director) }.getOrNull() ?: return null
        val core = bound.core.get()
        val quality = core?.let(api::currentQuality) ?: 0
        val audioId = core?.let(api::currentAudioStream) ?: 0
        val videoUrl = core?.let { api.currentPlayUrl(it, false) }.orEmpty()
        val audioUrl = core?.let { api.currentPlayUrl(it, true) }.orEmpty()
        return LivePlayback(page, quality, audioId, videoUrl, audioUrl)
    }

    private class IntentIdentity(val bvid: String?, val aid: Long?, val cid: Long?)

    private fun extractFromIntent(activity: Activity): IntentIdentity {
        val intent = activity.intent ?: return IntentIdentity(null, null, null)
        var bvid: String? = null
        for (key in listOf("bvid", "bv_id", "video_bvid", "url", "link")) {
            val value = runCatching { intent.getStringExtra(key) }.getOrNull()
            VideoToolsCodec.extractBvidFromText(value)?.let {
                bvid = it
                break
            }
        }
        val dataStr = intent.data?.toString()
        if (bvid == null) {
            bvid = VideoToolsCodec.extractBvidFromText(dataStr)
        }
        val extraAid = runCatching { intent.getLongExtra("aid", 0L) }.getOrDefault(0L)
            .takeIf { it > 0L }
            ?: runCatching { intent.getStringExtra("aid")?.toLongOrNull() }.getOrNull()?.takeIf { it > 0L }
            ?: VideoToolsCodec.extractAidFromUri(dataStr)
        val extraCid = runCatching { intent.getLongExtra("cid", 0L) }.getOrDefault(0L)
            .takeIf { it > 0L }
            ?: runCatching { intent.getStringExtra("cid")?.toLongOrNull() }.getOrNull()?.takeIf { it > 0L }
        return IntentIdentity(bvid, extraAid, extraCid)
    }

    private fun extractBvidFromViews(activity: Activity): String? {
        val decor = activity.window?.decorView as? ViewGroup ?: return null
        return findBvidInTree(decor)
    }

    private fun findBvidInTree(view: View): String? {
        if (view is TextView) {
            VideoToolsCodec.extractBvidFromText(view.text?.toString())?.let { return it }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findBvidInTree(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private companion object {
        const val CACHE_SIZE = 32

        fun <K, V> lruMap(maxEntries: Int) = object : LinkedHashMap<K, V>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>): Boolean = size > maxEntries
        }
    }
}
