package io.github.bilienhancer.hook

import android.os.Looper
import io.github.bilienhancer.core.RecommendationDetails
import io.github.bilienhancer.core.RecommendationQuery
import io.github.bilienhancer.net.BiliWebHttp
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Shared by the two feeds. Network latency is bounded per reply, never multiplied by the number of videos. */
internal class RecommendationLookups(
    private val fetch: (RecommendationQuery) -> RecommendationDetails? = BiliWebHttp::recommendationDetails,
    private val onMain: () -> Boolean = { Looper.getMainLooper().isCurrentThread },
    private val budgetMs: Long = 900,
) {
    private class Entry(val details: RecommendationDetails?, val expires: Long)

    private class Pending(@Volatile var deadline: Long) {
        val done = CompletableFuture<Unit>()
    }

    private val cache = LinkedHashMap<RecommendationQuery, Entry>(512, 0.75f, true)
    private val pending = mutableMapOf<RecommendationQuery, Pending>()
    @Volatile private var retryAfter: Long? = null
    private val pool by lazy {
        ThreadPoolExecutor(
            4, 4, 30, TimeUnit.SECONDS, ArrayBlockingQueue(32),
            { task -> Thread(task, "BiliEnhancer-recommendations").apply { isDaemon = true } },
        ).apply { allowCoreThreadTimeOut(true) }
    }

    fun lookup(queries: Set<RecommendationQuery>, firstPage: Boolean = false): Map<RecommendationQuery, RecommendationDetails> {
        val now = System.nanoTime()
        // View also carries the title, author and chapters. Keep its wait short, but warm the cache
        // for the replacement AIRelateAsync reply under the usual bounded worker deadline.
        val deadline = now + TimeUnit.MILLISECONDS.toNanos(if (firstPage) minOf(budgetMs, 350) else budgetMs)
        val workUntil = now + TimeUnit.MILLISECONDS.toNanos(budgetMs)
        val jobs = queries.mapNotNull { request(it, workUntil) }
        if (jobs.isNotEmpty() && !onMain()) {
            try {
                CompletableFuture.allOf(*jobs.toTypedArray()).get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
            } catch (_: TimeoutException) {
                // Use the results that arrived in time. In-flight requests can still fill the cache.
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        return synchronized(cache) {
            buildMap { for (query in queries) cache[query]?.details?.let { put(query, it) } }
        }
    }

    private fun paused() = retryAfter?.let { it - System.nanoTime() > 0 } == true

    private fun remember(query: RecommendationQuery, details: RecommendationDetails?) = synchronized(cache) {
        val now = System.nanoTime()
        val ttl = if (details == null) 10L else 1800L
        cache[query] = Entry(details, now + TimeUnit.SECONDS.toNanos(ttl))
        if (cache.size > 512) cache.remove(cache.keys.first())
    }

    private fun request(query: RecommendationQuery, deadline: Long): CompletableFuture<Unit>? = synchronized(cache) {
        val cached = cache[query]
        if (cached != null && cached.expires - System.nanoTime() > 0) return null
        cache.remove(query)
        pending[query]?.let {
            if (deadline - it.deadline > 0) it.deadline = deadline
            return it.done
        }
        if (paused()) return null
        val job = Pending(deadline)
        pending[query] = job
        try {
            pool.execute {
                try {
                    if (!paused() && job.deadline - System.nanoTime() > 0) {
                        val result = try {
                            fetch(query)
                        } catch (_: BiliWebHttp.RateLimited) {
                            retryAfter = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
                            null
                        } catch (_: Exception) {
                            null
                        }
                        remember(query, result)
                    }
                } finally {
                    synchronized(cache) { pending.remove(query) }
                    job.done.complete(Unit)
                }
            }
            job.done
        } catch (_: RejectedExecutionException) {
            pending.remove(query)
            null
        }
    }
}
