package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Bvid
import io.github.bilienhancer.core.Marks
import io.github.bilienhancer.core.RawSegment
import io.github.bilienhancer.core.SponsorBlock
import io.github.bilienhancer.core.VideoPage
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future

/** Playback and dialogs share a lookup. Only the last consumer leaving may interrupt its network requests. */
internal class SponsorLookups(
    private val executor: ExecutorService,
    private val clock: () -> Long,
    private val download: (bvid: String, page: VideoPage, operation: Int) -> String,
) {
    class Data(val marks: Marks, val raw: List<RawSegment>)
    private class Video(val body: String, val rows: List<RawSegment>, val fetchedAt: Long)
    private class Job(val operation: Int) {
        val result = CompletableFuture<Data>()
        var consumers = 0
        var task: Future<*>? = null
        var cacheable = true
    }

    class Lease(val result: CompletableFuture<Data>, val release: () -> Unit)

    private val jobs = HashMap<VideoPage, Job>()
    private val videos = object : LinkedHashMap<Long, Video>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Video>) = size > 32
    }
    private val misses = object : LinkedHashMap<VideoPage, Long>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<VideoPage, Long>) = size > 32
    }

    /** [operation] is what the notes call the lookup when this starts it. */
    @Synchronized
    fun acquire(page: VideoPage, operation: Int = 0): Lease {
        val job = jobs[page] ?: Job(operation).also { new ->
            jobs[page] = new
            new.task = executor.submit {
                try {
                    new.result.complete(load(page, new))
                } catch (t: Throwable) {
                    new.result.completeExceptionally(t)
                } finally {
                    synchronized(this) { jobs.remove(page, new) }
                }
            }
        }
        job.consumers++
        var released = false
        return Lease(job.result) {
            synchronized(this) {
                if (!released && --job.consumers == 0 && jobs.remove(page, job)) cancel(job)
                released = true
            }
        }
    }

    @Synchronized
    fun invalidate(page: VideoPage) {
        videos.remove(page.aid)
        misses.keys.removeAll { it.aid == page.aid }
        // A sibling request started before submission may finish later with the old video bucket.
        jobs.forEach { (key, job) -> if (key.aid == page.aid) job.cacheable = false }
        jobs.remove(page)?.let(::cancel)
    }

    private fun cancel(job: Job) {
        if (job.result.cancel(false)) job.task?.cancel(true)
    }

    private fun load(page: VideoPage, job: Job): Data {
        val bvid = Bvid.of(page.aid)
        val cid = page.cid.toString()
        val missing: Boolean
        val cached = synchronized(this) {
            val now = clock()
            missing = (misses[page] ?: 0L) > now
            videos[page.aid]?.takeIf { now - it.fetchedAt < VIDEO_TTL_MS }
        }
        // Reuse sibling pages only on a positive match. An absent cid may just be lagging on this mirror.
        val video = cached?.takeIf { it.rows.any { row -> row.cid.isEmpty() || row.cid == cid } } ?: run {
            if (missing) return Data(Marks.NONE, emptyList())
            val body = download(bvid, page, job.operation)
            Video(body, SponsorBlock.parseAll(body, bvid), clock())
        }
        val data = Data(
            SponsorBlock.parse(video.body, bvid, page),
            video.rows.filter { it.cid.isEmpty() || it.cid == cid },
        )
        synchronized(this) {
            if (job.cacheable && jobs[page] === job && video !== cached) {
                if (video.rows.isNotEmpty()) videos[page.aid] = video
                if (data.raw.isEmpty() && data.marks == Marks.NONE) misses[page] = clock() + MISS_TTL_MS
            }
        }
        return data
    }

    private companion object {
        const val VIDEO_TTL_MS = 300_000L
        const val MISS_TTL_MS = 60_000L
    }
}
